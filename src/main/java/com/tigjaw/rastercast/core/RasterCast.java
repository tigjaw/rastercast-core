package com.tigjaw.rastercast.core;

import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Public facade for reading, converting, and writing raster images in RasterCast.
 * <p>
 * This library is completely headless and free of UI dependencies.
 */
public final class RasterCast {

    private RasterCast() {
    }

    /**
     * Reads an image file from disk. For multi-frame {@code .ico} files, selects the
     * highest-resolution frame (breaking ties by pixel bit depth).
     */
    public static BufferedImage read(Path input) throws IOException {
        return ImageCodec.read(input);
    }

    /**
     * Reads all image frames from {@code input}. For {@code .ico} files this returns every
     * embedded icon size; for single-frame formats it returns a one-element list.
     */
    public static List<BufferedImage> readAllImages(Path input) throws IOException {
        return ImageCodec.readAll(input);
    }

    /**
     * Converts a single image to {@code targetFormat} using default {@link ConversionOptions}.
     */
    public static ConversionResult convert(Path input, ImageFormat targetFormat) {
        Objects.requireNonNull(targetFormat, "targetFormat must not be null");
        return convert(input, ConversionOptions.builder(targetFormat).build());
    }

    /**
     * Converts a single image according to {@code options}, resolving the output path automatically.
     */
    public static ConversionResult convert(Path input, ConversionOptions options) {
        return convert(input, null, options);
    }

    /**
     * Converts a single image to {@code explicitOutput} (or an automatically resolved sibling/output
     * directory path when {@code explicitOutput} is {@code null}) according to {@code options}.
     */
    public static ConversionResult convert(
            Path input,
            Path explicitOutput,
            ConversionOptions options) {
        Objects.requireNonNull(input, "input must not be null");
        Objects.requireNonNull(options, "options must not be null");

        ImageFormat sourceFormat = ImageFormat.fromPath(input).orElse(null);
        ImageFormat targetFormat = options.targetFormat();

        try {
            Path desiredOutput = explicitOutput != null
                    ? explicitOutput
                    : resolveOutputPath(input, targetFormat, options.outputDirectory());

            boolean hasExplicitLossyQuality = options.hasExplicitLossyQuality();
            boolean hasActiveTransformation = options.resizeSpec().isActive() || hasExplicitLossyQuality;
            boolean sameDirectoryInPlace = false;

            // Critical safety rule 1: protect in-place same-format conversions (including aliases
            // like .jpeg -> JPG and .tiff -> TIF) before conflict resolution, writing, or deleting.
            if (explicitOutput == null
                    && Files.isRegularFile(input)
                    && sourceFormat == targetFormat) {
                Path inputParent = input.toAbsolutePath().normalize().getParent();
                Path outputParent = desiredOutput.toAbsolutePath().normalize().getParent();
                sameDirectoryInPlace = options.outputDirectory() == null
                        || isSameFileSafe(inputParent, outputParent);
                if (sameDirectoryInPlace && !hasActiveTransformation) {
                    return ConversionResult.skipped(
                            input,
                            input,
                            sourceFormat,
                            targetFormat,
                            "Already in " + targetFormat.name() + " format — skipped to protect original");
                }
            }

            // Critical safety rule 2: detect same-file before any conflict policy or write!
            boolean desiredIsSameAsSource = Files.isRegularFile(input)
                    && Files.exists(desiredOutput)
                    && isSameFileSafe(input, desiredOutput);

            Path finalOutput = desiredOutput;
            if (desiredIsSameAsSource) {
                if (explicitOutput != null || !sameDirectoryInPlace || !hasActiveTransformation) {
                    String skipMessage = sourceFormat == targetFormat && !hasActiveTransformation
                            ? "Already in " + targetFormat.name() + " format — skipped to protect original"
                            : "Output resolves to source file — skipped to protect original";
                    return ConversionResult.skipped(
                            input,
                            desiredOutput,
                            sourceFormat,
                            targetFormat,
                            skipMessage);
                }

                // Active same-directory, same-format transformation: NEVER overwrite source in place.
                switch (options.conflictPolicy()) {
                    case RENAME_UNIQUE:
                        finalOutput = resolveUniquePath(desiredOutput);
                        break;
                    case SKIP:
                    case OVERWRITE:
                        return ConversionResult.skipped(
                                input,
                                desiredOutput,
                                sourceFormat,
                                targetFormat,
                                "Output resolves to source file — skipped to protect original");
                    default:
                        throw new IllegalStateException("Unhandled ConflictPolicy: " + options.conflictPolicy());
                }
            } else if (Files.exists(desiredOutput)) {
                switch (options.conflictPolicy()) {
                    case SKIP:
                        return ConversionResult.skipped(
                                input,
                                desiredOutput,
                                sourceFormat,
                                targetFormat,
                                "Output already exists (" + desiredOutput.getFileName() + ") — skipped");
                    case RENAME_UNIQUE:
                        finalOutput = resolveUniquePath(desiredOutput);
                        break;
                    case OVERWRITE:
                        finalOutput = desiredOutput;
                        break;
                    default:
                        throw new IllegalStateException("Unhandled ConflictPolicy: " + options.conflictPolicy());
                }
            }

            // Secondary guard in case resolved path still points to the source file
            if (Files.exists(finalOutput) && isSameFileSafe(input, finalOutput)) {
                return ConversionResult.skipped(
                        input,
                        finalOutput,
                        sourceFormat,
                        targetFormat,
                        "Output resolves to source file — skipped to protect original");
            }

            BufferedImage sourceImage = ImageCodec.read(input);
            if (sameDirectoryInPlace && !hasExplicitLossyQuality) {
                Dimension targetDims = ImageProcessor.computeTargetDimensions(
                        sourceImage.getWidth(),
                        sourceImage.getHeight(),
                        options.resizeSpec());
                if (targetDims.width == sourceImage.getWidth()
                        && targetDims.height == sourceImage.getHeight()) {
                    return ConversionResult.skipped(
                            input,
                            input,
                            sourceFormat,
                            targetFormat,
                            "Already fits within target dimensions in "
                                    + targetFormat.name() + " format — skipped to protect original");
                }
            }

            ImageProcessor.PreparedImage prepared =
                    ImageProcessor.prepareForFormat(sourceImage, targetFormat, options);

            ImageCodec.writeAtomic(
                    prepared.image(),
                    targetFormat,
                    finalOutput,
                    options.compressionQuality());

            if (!Files.exists(finalOutput) || Files.size(finalOutput) <= 0L) {
                throw new IOException("Converted output file verification failed: " + finalOutput);
            }

            boolean originalDeleted = false;
            String deleteWarning = null;
            if (options.deleteOriginals()) {
                if (!isSameFileSafe(input, finalOutput)) {
                    try {
                        Files.delete(input);
                        originalDeleted = true;
                    } catch (IOException | SecurityException ex) {
                        deleteWarning = "could not delete original (" + ex.getMessage() + ")";
                    }
                } else {
                    deleteWarning = "original preserved because output matches source";
                }
            }

            StringBuilder msg = new StringBuilder("Converted to ")
                    .append(finalOutput.getFileName());
            if (prepared.note() != null && !prepared.note().isEmpty()) {
                msg.append(" (").append(prepared.note()).append(')');
            }
            if (originalDeleted) {
                msg.append("; original deleted");
            } else if (deleteWarning != null) {
                msg.append("; ").append(deleteWarning);
            }

            return ConversionResult.converted(
                    input,
                    finalOutput,
                    sourceFormat,
                    targetFormat,
                    originalDeleted,
                    msg.toString());
        } catch (Exception ex) {
            String message = ex.getMessage();
            if (message == null || message.isBlank()) {
                message = ex.getClass().getSimpleName();
            }
            return ConversionResult.failed(input, sourceFormat, targetFormat, message, ex);
        }
    }

    /**
     * Converts a batch of images sequentially using {@code options}.
     */
    public static BatchConversionResult convertBatch(List<Path> inputs, ConversionOptions options) {
        return convertBatch(inputs, options, null, null);
    }

    /**
     * Converts a batch of images sequentially with optional progress callback and cooperative
     * cancellation check.
     */
    public static BatchConversionResult convertBatch(
            List<Path> inputs,
            ConversionOptions options,
            ConversionProgressListener listener,
            BooleanSupplier isCancelled) {
        Objects.requireNonNull(inputs, "inputs must not be null");
        Objects.requireNonNull(options, "options must not be null");

        List<Path> snapshot = List.copyOf(inputs);
        int total = snapshot.size();
        List<ConversionResult> results = new ArrayList<>(total);
        boolean cancelled = false;

        for (int i = 0; i < total; i++) {
            Path input = snapshot.get(i);
            if (!cancelled && isCancelRequested(isCancelled)) {
                cancelled = true;
            }

            ConversionResult result;
            if (cancelled) {
                ImageFormat srcFmt = ImageFormat.fromPath(input).orElse(null);
                result = ConversionResult.cancelled(input, srcFmt, options.targetFormat());
            } else {
                result = convert(input, options);
            }

            results.add(result);
            if (listener != null) {
                listener.onFileProcessed(i + 1, total, result);
            }
        }

        return new BatchConversionResult(
                results,
                options.targetFormat(),
                options.deleteOriginals(),
                cancelled);
    }

    /**
     * Resolves the default output path for {@code input} converted to {@code targetFormat}.
     * When {@code outputDirectory} is {@code null}, resolves a sibling path safely even when
     * {@code input.getParent()} is {@code null}.
     */
    public static Path resolveOutputPath(
            Path input,
            ImageFormat targetFormat,
            Path outputDirectory) {
        Objects.requireNonNull(input, "input must not be null");
        Objects.requireNonNull(targetFormat, "targetFormat must not be null");

        String baseName = ImageFormat.extractBaseName(input);
        String outputFileName = baseName + "." + targetFormat.primaryExtension();
        if (outputDirectory != null) {
            return outputDirectory.resolve(outputFileName);
        }
        return input.resolveSibling(outputFileName);
    }

    /**
     * Returns {@code desiredOutput} if it does not yet exist; otherwise returns the first
     * non-existing sibling of the form {@code stem (1).ext}, {@code stem (2).ext}, etc.
     */
    public static Path resolveUniquePath(Path desiredOutput) {
        Objects.requireNonNull(desiredOutput, "desiredOutput must not be null");
        if (!Files.exists(desiredOutput)) {
            return desiredOutput;
        }

        Path fileNamePath = desiredOutput.getFileName();
        if (fileNamePath == null) {
            throw new IllegalArgumentException("desiredOutput has no file name: " + desiredOutput);
        }
        String fileName = fileNamePath.toString();
        int dotIndex = fileName.lastIndexOf('.');
        String stem;
        String suffix;
        if (dotIndex > 0 && dotIndex < fileName.length() - 1) {
            stem = fileName.substring(0, dotIndex);
            suffix = fileName.substring(dotIndex);
        } else {
            stem = fileName;
            suffix = "";
        }

        for (int index = 1; index < Integer.MAX_VALUE; index++) {
            Path candidate = desiredOutput.resolveSibling(stem + " (" + index + ")" + suffix);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to allocate unique filename for " + desiredOutput);
    }

    /**
     * Writes a multi-size {@code .ico} file containing all supplied image frames atomically.
     * Each frame must be at most 256x256 pixels.
     */
    public static void writeIco(List<BufferedImage> images, Path output) throws IOException {
        ImageCodec.writeMultiIcoAtomic(images, output);
    }

    /**
     * Exports each cropped icon specification as its own multi-size {@code .ico} file using
     * automatic non-upscaled Windows icon mipmaps. Source files are never overwritten or deleted.
     */
    public static IconExportResult exportIconsAsIco(
            List<IconSourceSpec> specs,
            Path outputDirectory,
            ConflictPolicy conflictPolicy,
            ConversionProgressListener listener,
            BooleanSupplier isCancelled) {
        Objects.requireNonNull(specs, "specs must not be null");
        ConflictPolicy effectivePolicy = conflictPolicy != null ? conflictPolicy : ConflictPolicy.RENAME_UNIQUE;

        List<IconSourceSpec> snapshot = List.copyOf(specs);
        int total = snapshot.size();
        List<ConversionResult> results = new ArrayList<>(total);
        boolean cancelled = false;

        for (int i = 0; i < total; i++) {
            IconSourceSpec spec = snapshot.get(i);
            Path input = spec.sourcePath();
            ImageFormat sourceFormat = ImageFormat.fromPath(input).orElse(null);

            if (!cancelled && isCancelRequested(isCancelled)) {
                cancelled = true;
            }

            ConversionResult result;
            if (cancelled) {
                result = ConversionResult.cancelled(input, sourceFormat, ImageFormat.ICO);
            } else {
                result = exportSingleIconAsIco(spec, outputDirectory, effectivePolicy);
            }

            results.add(result);
            if (listener != null) {
                listener.onFileProcessed(i + 1, total, result);
            }
        }

        return new IconExportResult(results, cancelled);
    }

    /**
     * Compiles all cropped icon specifications in list order into a single Windows PE32
     * resource-only {@code .dll} / {@code .icl} icon library written atomically.
     * If any source fails or cancellation is requested, no output file is written.
     */
    public static IconLibraryResult buildIconLibrary(
            List<IconSourceSpec> specs,
            Path outputDllPath,
            ConversionProgressListener listener,
            BooleanSupplier isCancelled) {
        return IconLibraryWriter.buildLibrary(specs, outputDllPath, listener, isCancelled);
    }

    private static ConversionResult exportSingleIconAsIco(
            IconSourceSpec spec,
            Path outputDirectory,
            ConflictPolicy conflictPolicy) {
        Path input = spec.sourcePath();
        ImageFormat sourceFormat = ImageFormat.fromPath(input).orElse(null);

        try {
            Path desiredOutput = resolveOutputPath(input, ImageFormat.ICO, outputDirectory);
            Path finalOutput = desiredOutput;

            boolean isSameAsSource = Files.isRegularFile(input)
                    && Files.exists(desiredOutput)
                    && isSameFileSafe(input, desiredOutput);

            if (isSameAsSource) {
                switch (conflictPolicy) {
                    case RENAME_UNIQUE:
                        finalOutput = resolveUniquePath(desiredOutput);
                        break;
                    case SKIP:
                    case OVERWRITE:
                        return ConversionResult.skipped(
                                input,
                                desiredOutput,
                                sourceFormat,
                                ImageFormat.ICO,
                                "Output resolves to source file — skipped to protect original");
                    default:
                        throw new IllegalStateException("Unhandled ConflictPolicy: " + conflictPolicy);
                }
            } else if (Files.exists(desiredOutput)) {
                switch (conflictPolicy) {
                    case SKIP:
                        return ConversionResult.skipped(
                                input,
                                desiredOutput,
                                sourceFormat,
                                ImageFormat.ICO,
                                "Output already exists (" + desiredOutput.getFileName() + ") — skipped");
                    case RENAME_UNIQUE:
                        finalOutput = resolveUniquePath(desiredOutput);
                        break;
                    case OVERWRITE:
                        finalOutput = desiredOutput;
                        break;
                    default:
                        throw new IllegalStateException("Unhandled ConflictPolicy: " + conflictPolicy);
                }
            }

            // Secondary guard to guarantee source files are never overwritten
            if (Files.isRegularFile(input)
                    && Files.exists(finalOutput)
                    && isSameFileSafe(input, finalOutput)) {
                return ConversionResult.skipped(
                        input,
                        finalOutput,
                        sourceFormat,
                        ImageFormat.ICO,
                        "Output resolves to source file — skipped to protect original");
            }

            BufferedImage sourceImage = ImageCodec.read(input);
            BufferedImage croppedSquare = IconMipmapGenerator.cropForIcon(sourceImage, spec.cropBounds());
            List<BufferedImage> mipmaps = IconMipmapGenerator.generateMipmaps(croppedSquare, spec.maskSpec());

            ImageCodec.writeMultiIcoAtomic(mipmaps, finalOutput);

            if (!Files.exists(finalOutput) || Files.size(finalOutput) <= 0L) {
                throw new IOException("Exported ICO verification failed: " + finalOutput);
            }

            int frameCount = mipmaps.size();
            int minSize = mipmaps.get(0).getWidth();
            int maxSize = mipmaps.get(frameCount - 1).getWidth();
            String sizeRange = minSize == maxSize
                    ? minSize + "px"
                    : minSize + "\u2013" + maxSize + "px";
            String message = "Exported " + finalOutput.getFileName()
                    + " (" + frameCount + (frameCount == 1 ? " size: " : " sizes: ") + sizeRange + ")";

            return ConversionResult.converted(
                    input,
                    finalOutput,
                    sourceFormat,
                    ImageFormat.ICO,
                    false,
                    message);
        } catch (Exception ex) {
            String message = ex.getMessage();
            if (message == null || message.isBlank()) {
                message = ex.getClass().getSimpleName();
            }
            return ConversionResult.failed(input, sourceFormat, ImageFormat.ICO, message, ex);
        }
    }

    private static boolean isCancelRequested(BooleanSupplier isCancelled) {
        return Thread.currentThread().isInterrupted()
                || (isCancelled != null && isCancelled.getAsBoolean());
    }

    private static boolean isSameFileSafe(Path first, Path second) {
        if (first == null || second == null) {
            return false;
        }
        try {
            if (Files.exists(first) && Files.exists(second)) {
                return Files.isSameFile(first, second);
            }
        } catch (IOException ignored) {
            // Fall back to normalized path comparison below.
        }
        return first.toAbsolutePath().normalize().equals(second.toAbsolutePath().normalize());
    }
}
