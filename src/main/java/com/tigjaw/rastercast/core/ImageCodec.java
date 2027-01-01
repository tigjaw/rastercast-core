package com.tigjaw.rastercast.core;

import java.awt.image.BufferedImage;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/**
 * Package-private low-level image I/O facade coordinating {@link ImageIO} and RasterCast's
 * pure-Java ICO codecs with atomic temporary-file writes and deterministic stream closing.
 */
final class ImageCodec {

    private ImageCodec() {
    }

    static BufferedImage read(Path path) throws IOException {
        validateReadableFile(path);

        ImageFormat detected = ImageFormat.fromPath(path).orElse(null);
        if (detected == ImageFormat.ICO) {
            List<BufferedImage> frames = readIcoFrames(path);
            return selectBestFrame(frames);
        }

        return readWithImageIo(path);
    }

    static List<BufferedImage> readAll(Path path) throws IOException {
        validateReadableFile(path);

        ImageFormat detected = ImageFormat.fromPath(path).orElse(null);
        if (detected == ImageFormat.ICO) {
            return readIcoFrames(path);
        }

        return List.of(readWithImageIo(path));
    }

    static void writeAtomic(BufferedImage image, ImageFormat format, Path output) throws IOException {
        writeAtomic(image, format, output, ConversionOptions.DEFAULT_COMPRESSION_QUALITY);
    }

    static void writeAtomic(
            BufferedImage image,
            ImageFormat format,
            Path output,
            float compressionQuality) throws IOException {
        Objects.requireNonNull(image, "image must not be null");
        Objects.requireNonNull(format, "format must not be null");
        Objects.requireNonNull(output, "output must not be null");

        if (format == ImageFormat.ICO) {
            writeMultiIcoAtomic(List.of(image), output);
            return;
        }

        Path normalizedOutput = output.toAbsolutePath().normalize();
        Path targetDir = normalizedOutput.getParent();
        if (targetDir == null) {
            throw new IOException("Cannot determine parent directory for output: " + output);
        }
        Files.createDirectories(targetDir);

        Path tempFile = Files.createTempFile(targetDir, ".rastercast-", "." + format.primaryExtension());
        try {
            if (format.supportsCompressionQuality()) {
                writeWithQuality(image, format, tempFile, compressionQuality);
            } else {
                String writerName = format.imageIoName();
                boolean written;
                try {
                    written = ImageIO.write(image, writerName, tempFile.toFile());
                } catch (RuntimeException ex) {
                    throw new IOException("Failed to encode image as " + format.displayName(), ex);
                }
                if (!written) {
                    throw new IOException("No ImageIO writer available for format " + format.displayName());
                }
            }

            verifyNonEmpty(tempFile, format.displayName());
            moveReplacing(tempFile, normalizedOutput);
        } finally {
            safeDeleteTemp(tempFile);
        }
    }

    private static void writeWithQuality(
            BufferedImage image,
            ImageFormat format,
            Path tempFile,
            float compressionQuality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(format.imageIoName());
        if (!writers.hasNext()) {
            throw new IOException("No ImageIO writer available for format " + format.displayName());
        }

        ImageWriter writer = writers.next();
        try {
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(tempFile.toFile())) {
                if (ios == null) {
                    throw new IOException("Unable to create ImageOutputStream for " + format.displayName());
                }
                writer.setOutput(ios);
                ImageWriteParam param = writer.getDefaultWriteParam();
                if (param.canWriteCompressed()) {
                    param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    if (param.getCompressionType() == null) {
                        String[] types = param.getCompressionTypes();
                        if (types != null && types.length > 0) {
                            param.setCompressionType(types[0]);
                        }
                    }
                    float clamped = Math.max(
                            ConversionOptions.MIN_COMPRESSION_QUALITY,
                            Math.min(ConversionOptions.MAX_COMPRESSION_QUALITY, compressionQuality));
                    param.setCompressionQuality(clamped);
                }
                writer.write(null, new IIOImage(image, null, null), param);
                ios.flush();
            } catch (RuntimeException ex) {
                throw new IOException("Failed to encode image as " + format.displayName(), ex);
            }
        } finally {
            writer.dispose();
        }
    }

    static void writeMultiIcoAtomic(List<BufferedImage> images, Path output) throws IOException {
        Objects.requireNonNull(images, "images must not be null");
        Objects.requireNonNull(output, "output must not be null");
        List<IcoFrameEncoder.EncodedFrame> encodedFrames = IcoFrameEncoder.encodeFrames(images);
        byte[] icoBytes = IcoFrameEncoder.encodeIcoFile(encodedFrames);
        writeBytesAtomic(icoBytes, output, "ico");
    }

    static void writeBytesAtomic(byte[] bytes, Path output, String tempExtension) throws IOException {
        Objects.requireNonNull(bytes, "bytes must not be null");
        Objects.requireNonNull(output, "output must not be null");
        if (bytes.length == 0) {
            throw new IOException("Output payload was empty for " + output);
        }

        String suffix = (tempExtension != null && !tempExtension.isBlank())
                ? "." + tempExtension.trim().replace(".", "")
                : ".tmp";

        Path normalizedOutput = output.toAbsolutePath().normalize();
        Path targetDir = normalizedOutput.getParent();
        if (targetDir == null) {
            throw new IOException("Cannot determine parent directory for output: " + output);
        }
        Files.createDirectories(targetDir);

        Path tempFile = Files.createTempFile(targetDir, ".rastercast-", suffix);
        try {
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(tempFile))) {
                out.write(bytes);
                out.flush();
            }
            verifyNonEmpty(tempFile, suffix);
            moveReplacing(tempFile, normalizedOutput);
        } finally {
            safeDeleteTemp(tempFile);
        }
    }

    private static BufferedImage readWithImageIo(Path path) throws IOException {
        BufferedImage image;
        try {
            image = ImageIO.read(path.toFile());
        } catch (RuntimeException ex) {
            throw new IOException("Corrupted or unreadable image file: " + path.getFileName(), ex);
        }
        if (image == null) {
            throw new IOException("Unsupported, empty, or corrupted image file: " + path.getFileName());
        }
        return image;
    }

    private static List<BufferedImage> readIcoFrames(Path path) throws IOException {
        List<BufferedImage> decoded = IcoFrameDecoder.decode(path);
        if (decoded == null || decoded.isEmpty()) {
            throw new IOException("ICO file contains no readable image frames: " + path.getFileName());
        }
        return decoded;
    }

    private static BufferedImage selectBestFrame(List<BufferedImage> frames) {
        BufferedImage best = frames.get(0);
        long bestArea = (long) best.getWidth() * best.getHeight();
        int bestDepth = best.getColorModel().getPixelSize();

        for (int i = 1; i < frames.size(); i++) {
            BufferedImage candidate = frames.get(i);
            long area = (long) candidate.getWidth() * candidate.getHeight();
            int depth = candidate.getColorModel().getPixelSize();
            if (area > bestArea || (area == bestArea && depth > bestDepth)) {
                best = candidate;
                bestArea = area;
                bestDepth = depth;
            }
        }
        return best;
    }

    private static void validateReadableFile(Path path) throws IOException {
        Objects.requireNonNull(path, "path must not be null");
        if (!Files.exists(path)) {
            throw new IOException("File does not exist: " + path);
        }
        if (!Files.isRegularFile(path)) {
            throw new IOException("Path is not a regular file: " + path);
        }
        if (!Files.isReadable(path)) {
            throw new IOException("File is not readable: " + path);
        }
    }

    private static void verifyNonEmpty(Path file, String label) throws IOException {
        if (!Files.exists(file) || Files.size(file) <= 0L) {
            throw new IOException("Encoded output file was empty for " + label);
        }
    }

    private static void moveReplacing(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void safeDeleteTemp(Path tempFile) {
        try {
            Files.deleteIfExists(tempFile);
        } catch (IOException ignored) {
            // Best-effort cleanup of temporary sibling file.
        }
    }
}
