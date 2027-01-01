package com.tigjaw.rastercast.core;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Package-private coordinator that streams icon source specifications, builds mipmaps and
 * encoded frames one image at a time (or passes through untouched library icons losslessly),
 * and writes Windows PE32 {@code .dll} / {@code .icl} resource-only icon libraries atomically.
 */
final class IconLibraryWriter {

    private IconLibraryWriter() {
    }

    static IconLibraryResult buildLibrary(
            List<IconSourceSpec> specs,
            Path outputDllPath,
            ConversionProgressListener listener,
            BooleanSupplier isCancelled) {
        Objects.requireNonNull(specs, "specs must not be null");
        Objects.requireNonNull(outputDllPath, "outputDllPath must not be null");

        List<IconSourceSpec> snapshot = List.copyOf(specs);
        if (snapshot.isEmpty()) {
            return IconLibraryResult.failed(
                    outputDllPath,
                    List.of(),
                    "At least one icon image is required to build an icon library.",
                    new IllegalArgumentException("Empty icon source list"));
        }

        int total = snapshot.size();
        List<byte[]> allRtIcons = new ArrayList<>();
        List<byte[]> allGroupIcons = new ArrayList<>(total);
        List<ConversionResult> itemResults = new ArrayList<>(total);

        int nextRtIconId = 1;
        boolean cancelled = false;
        ConversionResult firstFailure = null;

        Map<Path, IconLibraryReader> readers = new HashMap<>();
        try {
            for (int i = 0; i < total; i++) {
                IconSourceSpec spec = snapshot.get(i);
                Path sourcePath = spec.sourcePath();
                ImageFormat sourceFormat = spec.isLibrarySource()
                        ? ImageFormat.ICO
                        : ImageFormat.fromPath(sourcePath).orElse(null);

                if (!cancelled && isCancelRequested(isCancelled)) {
                    cancelled = true;
                }

                if (cancelled) {
                    ConversionResult cancelRes = ConversionResult.cancelled(sourcePath, sourceFormat, ImageFormat.ICO);
                    itemResults.add(cancelRes);
                    notifyListener(listener, i + 1, total, cancelRes);
                    continue;
                }

                if (firstFailure != null) {
                    ConversionResult skippedAfterFail = ConversionResult.cancelled(sourcePath, sourceFormat, ImageFormat.ICO);
                    itemResults.add(skippedAfterFail);
                    notifyListener(listener, i + 1, total, skippedAfterFail);
                    continue;
                }

                try {
                    String detail;
                    if (spec.isLibrarySource() && spec.isAutoCentered() && spec.maskSpec().isIdentity()) {
                        // Lossless passthrough: preserve exact RT_ICON payloads and directory bytes
                        IconLibraryReader reader = getOrOpenReader(readers, sourcePath);
                        List<IcoFrameEncoder.RawIconFrame> rawFrames =
                                reader.readRawFrames(spec.libraryGroupId());
                        int[] frameIds = new int[rawFrames.size()];
                        for (int f = 0; f < rawFrames.size(); f++) {
                            if (nextRtIconId > 65535) {
                                throw new IllegalArgumentException(
                                        "Icon library exceeds Windows PE limit of 65,535 total icon frames");
                            }
                            frameIds[f] = nextRtIconId++;
                            allRtIcons.add(rawFrames.get(f).payload());
                        }
                        allGroupIcons.add(IcoFrameEncoder.encodeRawGroupIconResource(rawFrames, frameIds));
                        detail = "Copied " + rawFrames.size()
                                + (rawFrames.size() == 1 ? " size" : " sizes")
                                + " (lossless)";
                    } else {
                        // Stream one full-resolution source image at a time to keep heap bounded
                        BufferedImage source;
                        if (spec.isLibrarySource()) {
                            IconLibraryReader reader = getOrOpenReader(readers, sourcePath);
                            source = reader.readBestImage(spec.libraryGroupId());
                        } else {
                            source = ImageCodec.read(sourcePath);
                        }
                        BufferedImage cropped = IconMipmapGenerator.cropForIcon(source, spec.cropBounds());
                        List<BufferedImage> mipmaps = IconMipmapGenerator.generateMipmaps(cropped, spec.maskSpec());
                        List<IcoFrameEncoder.EncodedFrame> encodedFrames = IcoFrameEncoder.encodeFrames(mipmaps);

                        int[] frameIds = new int[encodedFrames.size()];
                        for (int f = 0; f < encodedFrames.size(); f++) {
                            if (nextRtIconId > 65535) {
                                throw new IllegalArgumentException(
                                        "Icon library exceeds Windows PE limit of 65,535 total icon frames");
                            }
                            frameIds[f] = nextRtIconId++;
                            allRtIcons.add(encodedFrames.get(f).payload());
                        }
                        byte[] groupPayload = IcoFrameEncoder.encodeGroupIconResource(encodedFrames, frameIds);
                        allGroupIcons.add(groupPayload);

                        detail = "Prepared " + encodedFrames.size()
                                + (encodedFrames.size() == 1 ? " size" : " sizes")
                                + " (" + cropped.getWidth() + "x" + cropped.getHeight() + " crop)";
                    }

                    ConversionResult itemRes = ConversionResult.converted(
                            sourcePath, outputDllPath, sourceFormat, ImageFormat.ICO, false, detail);
                    itemResults.add(itemRes);
                    notifyListener(listener, i + 1, total, itemRes);
                } catch (Exception ex) {
                    String msg = ex.getMessage();
                    if (msg == null || msg.isBlank()) {
                        msg = ex.getClass().getSimpleName();
                    }
                    ConversionResult failRes = ConversionResult.failed(sourcePath, sourceFormat, ImageFormat.ICO, msg, ex);
                    itemResults.add(failRes);
                    firstFailure = failRes;
                    notifyListener(listener, i + 1, total, failRes);
                }
            }
        } finally {
            // Strictly close all source library channels BEFORE building/overwriting outputDllPath
            closeAllQuietly(readers);
        }

        if (cancelled) {
            return IconLibraryResult.cancelled(
                    outputDllPath,
                    itemResults,
                    "Icon library build cancelled; no file was written.");
        }

        if (firstFailure != null) {
            return IconLibraryResult.failed(
                    outputDllPath,
                    itemResults,
                    "Failed to process " + fileNameOf(firstFailure.sourcePath()) + ": " + firstFailure.message(),
                    firstFailure.cause());
        }

        if (isCancelRequested(isCancelled)) {
            return IconLibraryResult.cancelled(
                    outputDllPath,
                    itemResults,
                    "Icon library build cancelled before writing output.");
        }

        try {
            byte[] dllBytes = PeResourceWriter.buildResourceDll(allRtIcons, allGroupIcons);
            String ext = extractExtensionOrDefault(outputDllPath, "dll");
            ImageCodec.writeBytesAtomic(dllBytes, outputDllPath, ext);

            if (!Files.exists(outputDllPath) || Files.size(outputDllPath) <= 0L) {
                throw new IOException("Icon library output verification failed: " + outputDllPath);
            }

            String summary = "Built " + fileNameOf(outputDllPath)
                    + " with " + allGroupIcons.size()
                    + (allGroupIcons.size() == 1 ? " icon" : " icons")
                    + " (" + allRtIcons.size() + " total frames)";
            return IconLibraryResult.succeeded(
                    outputDllPath,
                    allGroupIcons.size(),
                    allRtIcons.size(),
                    itemResults,
                    summary);
        } catch (Exception ex) {
            String msg = ex.getMessage();
            if (msg == null || msg.isBlank()) {
                msg = ex.getClass().getSimpleName();
            }
            return IconLibraryResult.failed(
                    outputDllPath,
                    itemResults,
                    "Failed to write icon library: " + msg,
                    ex);
        }
    }

    static IconLibraryReader getOrOpenReader(
            Map<Path, IconLibraryReader> readers,
            Path libraryPath) throws IOException {
        Path key = libraryPath.toAbsolutePath().normalize();
        IconLibraryReader existing = readers.get(key);
        if (existing != null) {
            return existing;
        }
        IconLibrary library = PeResourceReader.readLibrary(libraryPath);
        IconLibraryReader reader = library.openReader();
        readers.put(key, reader);
        return reader;
    }

    static void closeAllQuietly(Map<Path, IconLibraryReader> readers) {
        for (IconLibraryReader reader : readers.values()) {
            try {
                reader.close();
            } catch (IOException ignored) {
                // Best-effort cleanup of read-only file channels.
            }
        }
        readers.clear();
    }

    private static boolean isCancelRequested(BooleanSupplier isCancelled) {
        return Thread.currentThread().isInterrupted()
                || (isCancelled != null && isCancelled.getAsBoolean());
    }

    private static void notifyListener(
            ConversionProgressListener listener,
            int completed,
            int total,
            ConversionResult result) {
        if (listener != null) {
            listener.onFileProcessed(completed, total, result);
        }
    }

    private static String fileNameOf(Path path) {
        if (path == null) {
            return "(unknown)";
        }
        Path name = path.getFileName();
        return name != null ? name.toString() : path.toString();
    }

    private static String extractExtensionOrDefault(Path path, String fallback) {
        Path namePath = path.getFileName();
        if (namePath == null) {
            return fallback;
        }
        String name = namePath.toString();
        int dot = name.lastIndexOf('.');
        if (dot > 0 && dot < name.length() - 1) {
            return name.substring(dot + 1);
        }
        return fallback;
    }
}
