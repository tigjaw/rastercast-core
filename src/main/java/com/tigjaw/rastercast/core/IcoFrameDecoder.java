package com.tigjaw.rastercast.core;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.imageio.ImageIO;

/**
 * Package-private pure-Java Windows ICO decoder supporting both PNG-compressed frames
 * (Windows Vista+ ICO specification) and uncompressed {@code BI_RGB} DIB frames at
 * 32-bit, 24-bit, 8-bit, 4-bit, and 1-bit color depths with 1-bpp AND transparency masks.
 */
final class IcoFrameDecoder {

    static final long MAX_ICO_FILE_BYTES = 64L * 1024L * 1024L;

    private static final int ICONDIR_SIZE = 6;
    private static final int ICONDIRENTRY_SIZE = 16;
    private static final int BITMAP_INFO_HEADER_SIZE = 40;
    private static final int MAX_DIB_DIMENSION = 1024;
    private static final long BI_RGB = 0L;

    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private IcoFrameDecoder() {
    }

    static List<BufferedImage> decode(Path path) throws IOException {
        Objects.requireNonNull(path, "path must not be null");
        long fileSize = Files.size(path);
        if (fileSize < ICONDIR_SIZE) {
            throw new IOException("ICO file is too small (" + fileSize + " bytes): " + path.getFileName());
        }
        if (fileSize > MAX_ICO_FILE_BYTES) {
            throw new IOException(
                    "ICO file exceeds maximum supported size of "
                            + (MAX_ICO_FILE_BYTES / (1024L * 1024L)) + " MB (" + fileSize + " bytes): "
                            + path.getFileName());
        }
        byte[] data = Files.readAllBytes(path);
        return decode(data);
    }

    static List<BufferedImage> decode(byte[] data) throws IOException {
        Objects.requireNonNull(data, "data must not be null");
        if (data.length > MAX_ICO_FILE_BYTES) {
            throw new IOException(
                    "ICO payload exceeds maximum supported size of "
                            + (MAX_ICO_FILE_BYTES / (1024L * 1024L)) + " MB");
        }
        if (data.length < ICONDIR_SIZE) {
            throw new IOException("Truncated ICO header: expected at least 6 bytes, got " + data.length);
        }

        int idReserved = readU16LE(data, 0);
        int idType = readU16LE(data, 2);
        int idCount = readU16LE(data, 4);

        if (idReserved != 0) {
            throw new IOException("Invalid ICO header: idReserved must be 0, got " + idReserved);
        }
        if (idType != 1) {
            throw new IOException("Unsupported ICO resource type: expected 1 (ICO), got " + idType);
        }
        if (idCount < 1) {
            throw new IOException("ICO file contains no image entries (idCount = 0)");
        }

        long directoryEnd = ICONDIR_SIZE + (long) idCount * ICONDIRENTRY_SIZE;
        if (directoryEnd > data.length) {
            throw new IOException(
                    "Truncated ICO directory: requires " + directoryEnd + " bytes for "
                            + idCount + " entries, got " + data.length);
        }

        List<BufferedImage> frames = new ArrayList<>(idCount);
        for (int i = 0; i < idCount; i++) {
            int entryOffset = ICONDIR_SIZE + i * ICONDIRENTRY_SIZE;
            int rawHeight = data[entryOffset + 1] & 0xFF;
            int entryHeight = rawHeight == 0 ? 256 : rawHeight;
            long bytesInRes = readU32LE(data, entryOffset + 8);
            long imageOffset = readU32LE(data, entryOffset + 12);

            if (bytesInRes <= 0L) {
                throw new IOException("ICO frame " + i + " has invalid byte length: " + bytesInRes);
            }
            if (imageOffset < directoryEnd || imageOffset + bytesInRes > data.length) {
                throw new IOException(
                        "ICO frame " + i + " payload range [" + imageOffset + ", "
                                + (imageOffset + bytesInRes) + ") is out of bounds for file length "
                                + data.length);
            }

            int frameOffset = (int) imageOffset;
            int frameLength = (int) bytesInRes;
            if (isPng(data, frameOffset, frameLength)) {
                frames.add(decodePngFrame(data, frameOffset, frameLength, i));
            } else {
                frames.add(decodeDibFrame(data, frameOffset, frameLength, entryHeight, i));
            }
        }

        return List.copyOf(frames);
    }

    /**
     * Decodes a single raw {@code RT_ICON} / ICO frame payload (either PNG or {@code BI_RGB} DIB).
     */
    static BufferedImage decodeSingleFrame(byte[] payload, int entryHeight) throws IOException {
        Objects.requireNonNull(payload, "payload must not be null");
        if (payload.length == 0) {
            throw new IOException("Empty ICO frame payload");
        }
        int effectiveHeight = entryHeight > 0 ? entryHeight : 256;
        if (isPng(payload, 0, payload.length)) {
            return decodePngFrame(payload, 0, payload.length, 0);
        }
        return decodeDibFrame(payload, 0, payload.length, effectiveHeight, 0);
    }

    private static BufferedImage decodePngFrame(
            byte[] data,
            int offset,
            int length,
            int frameIndex) throws IOException {
        BufferedImage decoded;
        try (ByteArrayInputStream in = new ByteArrayInputStream(data, offset, length)) {
            decoded = ImageIO.read(in);
        } catch (RuntimeException ex) {
            throw new IOException("Corrupted PNG frame in ICO at index " + frameIndex, ex);
        }
        if (decoded == null) {
            throw new IOException("Unreadable PNG frame in ICO at index " + frameIndex);
        }
        return ImageProcessor.toArgb(decoded);
    }

    private static BufferedImage decodeDibFrame(
            byte[] data,
            int offset,
            int length,
            int entryHeight,
            int frameIndex) throws IOException {
        if (length < BITMAP_INFO_HEADER_SIZE) {
            throw new IOException(
                    "Truncated ICO DIB header at frame " + frameIndex + ": " + length + " bytes");
        }

        long biSize = readU32LE(data, offset);
        if (biSize < BITMAP_INFO_HEADER_SIZE || biSize > length) {
            throw new IOException(
                    "Invalid ICO DIB header size at frame " + frameIndex + ": " + biSize);
        }

        int biWidth = readS32LE(data, offset + 4);
        int biHeight = readS32LE(data, offset + 8);
        int biPlanes = readU16LE(data, offset + 12);
        int biBitCount = readU16LE(data, offset + 14);
        long biCompression = readU32LE(data, offset + 16);
        long biClrUsed = readU32LE(data, offset + 32);

        if (biWidth <= 0 || biWidth > MAX_DIB_DIMENSION) {
            throw new IOException(
                    "Unsupported ICO DIB width at frame " + frameIndex + ": " + biWidth);
        }
        if (biHeight == 0) {
            throw new IOException("Invalid ICO DIB height (0) at frame " + frameIndex);
        }
        if (biPlanes != 1) {
            throw new IOException(
                    "Unsupported ICO DIB planes at frame " + frameIndex + ": " + biPlanes);
        }
        if (biCompression != BI_RGB) {
            throw new IOException(
                    "Unsupported ICO DIB compression at frame " + frameIndex + ": " + biCompression);
        }
        if (biBitCount != 32 && biBitCount != 24 && biBitCount != 8 && biBitCount != 4 && biBitCount != 1) {
            throw new IOException(
                    "Unsupported ICO DIB bit depth at frame " + frameIndex + ": " + biBitCount);
        }

        int[] palette = null;
        long paletteBytes = 0L;
        if (biBitCount <= 8) {
            int maxColors = 1 << biBitCount;
            long colorCountLong = biClrUsed > 0L ? biClrUsed : maxColors;
            if (colorCountLong > maxColors) {
                throw new IOException(
                        "Invalid ICO color table length at frame " + frameIndex
                                + ": " + colorCountLong + " exceeds maximum " + maxColors
                                + " for " + biBitCount + "-bpp");
            }
            paletteBytes = colorCountLong * 4L;
            if (biSize + paletteBytes > length) {
                throw new IOException(
                        "Truncated ICO color table at frame " + frameIndex
                                + ": requires " + (biSize + paletteBytes) + " bytes, got " + length);
            }
            int colorCount = (int) colorCountLong;
            palette = new int[colorCount];
            int palOffset = offset + (int) biSize;
            for (int c = 0; c < colorCount; c++) {
                int entryPos = palOffset + c * 4;
                int b = data[entryPos] & 0xFF;
                int g = data[entryPos + 1] & 0xFF;
                int r = data[entryPos + 2] & 0xFF;
                palette[c] = (r << 16) | (g << 8) | b;
            }
        }

        long pixelDataRelOffset = biSize + paletteBytes;
        long availablePixelBytes = length - pixelDataRelOffset;

        long xorRowStrideLong = (((long) biWidth * biBitCount + 31L) / 32L) * 4L;
        long andRowStrideLong = (((long) biWidth + 31L) / 32L) * 4L;

        boolean topDown = biHeight < 0;
        long absBiHeight = Math.abs((long) biHeight);
        long frameHeightLong = resolveDibFrameHeight(
                absBiHeight, entryHeight, xorRowStrideLong, andRowStrideLong, availablePixelBytes);

        if (frameHeightLong <= 0L || frameHeightLong > MAX_DIB_DIMENSION) {
            throw new IOException(
                    "Unsupported ICO DIB height at frame " + frameIndex + ": " + frameHeightLong);
        }

        int width = biWidth;
        int height = (int) frameHeightLong;
        int xorRowStride = (int) xorRowStrideLong;
        int andRowStride = (int) andRowStrideLong;

        long xorSize = xorRowStrideLong * height;
        long andSize = andRowStrideLong * height;
        if (xorSize > availablePixelBytes) {
            throw new IOException(
                    "Truncated ICO DIB pixel data at frame " + frameIndex
                            + ": requires " + xorSize + " XOR bytes, only " + availablePixelBytes
                            + " bytes available");
        }
        boolean hasAndMask = (xorSize + andSize <= availablePixelBytes);

        int xorDataOffset = offset + (int) pixelDataRelOffset;
        int andDataOffset = xorDataOffset + (int) xorSize;

        int[] argbPixels = new int[width * height];
        switch (biBitCount) {
            case 32:
                decode32Bit(data, xorDataOffset, xorRowStride, andDataOffset, andRowStride,
                        hasAndMask, width, height, topDown, argbPixels);
                break;
            case 24:
                decode24Bit(data, xorDataOffset, xorRowStride, andDataOffset, andRowStride,
                        hasAndMask, width, height, topDown, argbPixels);
                break;
            case 8:
                decodeIndexed8Bit(data, xorDataOffset, xorRowStride, andDataOffset, andRowStride,
                        hasAndMask, palette, width, height, topDown, frameIndex, argbPixels);
                break;
            case 4:
                decodeIndexed4Bit(data, xorDataOffset, xorRowStride, andDataOffset, andRowStride,
                        hasAndMask, palette, width, height, topDown, frameIndex, argbPixels);
                break;
            case 1:
                decodeIndexed1Bit(data, xorDataOffset, xorRowStride, andDataOffset, andRowStride,
                        hasAndMask, palette, width, height, topDown, frameIndex, argbPixels);
                break;
            default:
                throw new IOException(
                        "Unsupported ICO DIB bit depth at frame " + frameIndex + ": " + biBitCount);
        }

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, argbPixels, 0, width);
        return image;
    }

    private static long resolveDibFrameHeight(
            long absBiHeight,
            int entryHeight,
            long xorRowStride,
            long andRowStride,
            long availablePixelBytes) {
        if (absBiHeight == 2L * entryHeight) {
            return entryHeight;
        }
        if ((absBiHeight & 1L) == 0L) {
            long halfHeight = absBiHeight / 2L;
            long fullXor = xorRowStride * absBiHeight;
            long halfXorAnd = xorRowStride * halfHeight + andRowStride * halfHeight;
            if (absBiHeight == entryHeight && availablePixelBytes == fullXor) {
                return absBiHeight;
            }
            if (halfHeight > 0L && halfHeight <= MAX_DIB_DIMENSION && halfXorAnd <= availablePixelBytes) {
                return halfHeight;
            }
            if (fullXor <= availablePixelBytes) {
                return absBiHeight;
            }
            return halfHeight;
        }
        return absBiHeight;
    }

    private static void decode32Bit(
            byte[] data,
            int xorDataOffset,
            int xorRowStride,
            int andDataOffset,
            int andRowStride,
            boolean hasAndMask,
            int width,
            int height,
            boolean topDown,
            int[] out) {
        boolean anyNonZeroAlpha = false;
        for (int row = 0; row < height; row++) {
            int y = topDown ? row : (height - 1 - row);
            int xorRowBase = xorDataOffset + row * xorRowStride;
            int dstRowBase = y * width;
            for (int x = 0; x < width; x++) {
                int p = xorRowBase + x * 4;
                int b = data[p] & 0xFF;
                int g = data[p + 1] & 0xFF;
                int r = data[p + 2] & 0xFF;
                int a = data[p + 3] & 0xFF;
                if (a != 0) {
                    anyNonZeroAlpha = true;
                }
                out[dstRowBase + x] = (a << 24) | (r << 16) | (g << 8) | b;
            }
        }

        // Legacy Windows 32-bit XRGB icons leave the alpha byte zero and rely on the 1-bpp AND mask.
        if (!anyNonZeroAlpha && hasAndMask) {
            for (int row = 0; row < height; row++) {
                int y = topDown ? row : (height - 1 - row);
                int andRowBase = andDataOffset + row * andRowStride;
                int dstRowBase = y * width;
                for (int x = 0; x < width; x++) {
                    if (isMaskedTransparent(data, andRowBase, x)) {
                        out[dstRowBase + x] = 0;
                    } else {
                        out[dstRowBase + x] = 0xFF000000 | (out[dstRowBase + x] & 0x00FFFFFF);
                    }
                }
            }
        }
    }

    private static void decode24Bit(
            byte[] data,
            int xorDataOffset,
            int xorRowStride,
            int andDataOffset,
            int andRowStride,
            boolean hasAndMask,
            int width,
            int height,
            boolean topDown,
            int[] out) {
        for (int row = 0; row < height; row++) {
            int y = topDown ? row : (height - 1 - row);
            int xorRowBase = xorDataOffset + row * xorRowStride;
            int andRowBase = andDataOffset + row * andRowStride;
            int dstRowBase = y * width;
            for (int x = 0; x < width; x++) {
                if (hasAndMask && isMaskedTransparent(data, andRowBase, x)) {
                    out[dstRowBase + x] = 0;
                } else {
                    int p = xorRowBase + x * 3;
                    int b = data[p] & 0xFF;
                    int g = data[p + 1] & 0xFF;
                    int r = data[p + 2] & 0xFF;
                    out[dstRowBase + x] = 0xFF000000 | (r << 16) | (g << 8) | b;
                }
            }
        }
    }

    private static void decodeIndexed8Bit(
            byte[] data,
            int xorDataOffset,
            int xorRowStride,
            int andDataOffset,
            int andRowStride,
            boolean hasAndMask,
            int[] palette,
            int width,
            int height,
            boolean topDown,
            int frameIndex,
            int[] out) throws IOException {
        for (int row = 0; row < height; row++) {
            int y = topDown ? row : (height - 1 - row);
            int xorRowBase = xorDataOffset + row * xorRowStride;
            int andRowBase = andDataOffset + row * andRowStride;
            int dstRowBase = y * width;
            for (int x = 0; x < width; x++) {
                int colorIndex = data[xorRowBase + x] & 0xFF;
                if (colorIndex >= palette.length) {
                    throw new IOException(
                            "ICO 8-bit palette index out of bounds at frame " + frameIndex
                                    + ": " + colorIndex + " >= " + palette.length);
                }
                if (hasAndMask && isMaskedTransparent(data, andRowBase, x)) {
                    out[dstRowBase + x] = 0;
                } else {
                    out[dstRowBase + x] = 0xFF000000 | palette[colorIndex];
                }
            }
        }
    }

    private static void decodeIndexed4Bit(
            byte[] data,
            int xorDataOffset,
            int xorRowStride,
            int andDataOffset,
            int andRowStride,
            boolean hasAndMask,
            int[] palette,
            int width,
            int height,
            boolean topDown,
            int frameIndex,
            int[] out) throws IOException {
        for (int row = 0; row < height; row++) {
            int y = topDown ? row : (height - 1 - row);
            int xorRowBase = xorDataOffset + row * xorRowStride;
            int andRowBase = andDataOffset + row * andRowStride;
            int dstRowBase = y * width;
            for (int x = 0; x < width; x++) {
                int packed = data[xorRowBase + (x >>> 1)] & 0xFF;
                int colorIndex = ((x & 1) == 0) ? ((packed >>> 4) & 0x0F) : (packed & 0x0F);
                if (colorIndex >= palette.length) {
                    throw new IOException(
                            "ICO 4-bit palette index out of bounds at frame " + frameIndex
                                    + ": " + colorIndex + " >= " + palette.length);
                }
                if (hasAndMask && isMaskedTransparent(data, andRowBase, x)) {
                    out[dstRowBase + x] = 0;
                } else {
                    out[dstRowBase + x] = 0xFF000000 | palette[colorIndex];
                }
            }
        }
    }

    private static void decodeIndexed1Bit(
            byte[] data,
            int xorDataOffset,
            int xorRowStride,
            int andDataOffset,
            int andRowStride,
            boolean hasAndMask,
            int[] palette,
            int width,
            int height,
            boolean topDown,
            int frameIndex,
            int[] out) throws IOException {
        for (int row = 0; row < height; row++) {
            int y = topDown ? row : (height - 1 - row);
            int xorRowBase = xorDataOffset + row * xorRowStride;
            int andRowBase = andDataOffset + row * andRowStride;
            int dstRowBase = y * width;
            for (int x = 0; x < width; x++) {
                int colorIndex = ((data[xorRowBase + (x >>> 3)] & 0xFF) >>> (7 - (x & 7))) & 1;
                if (colorIndex >= palette.length) {
                    throw new IOException(
                            "ICO 1-bit palette index out of bounds at frame " + frameIndex
                                    + ": " + colorIndex + " >= " + palette.length);
                }
                if (hasAndMask && isMaskedTransparent(data, andRowBase, x)) {
                    out[dstRowBase + x] = 0;
                } else {
                    out[dstRowBase + x] = 0xFF000000 | palette[colorIndex];
                }
            }
        }
    }

    private static boolean isMaskedTransparent(byte[] data, int andRowBase, int x) {
        return (data[andRowBase + (x >>> 3)] & (0x80 >>> (x & 7))) != 0;
    }

    private static boolean isPng(byte[] data, int offset, int length) {
        if (length < PNG_SIGNATURE.length) {
            return false;
        }
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (data[offset + i] != PNG_SIGNATURE[i]) {
                return false;
            }
        }
        return true;
    }

    private static int readU16LE(byte[] buf, int offset) {
        return (buf[offset] & 0xFF) | ((buf[offset + 1] & 0xFF) << 8);
    }

    private static int readS32LE(byte[] buf, int offset) {
        return (buf[offset] & 0xFF)
                | ((buf[offset + 1] & 0xFF) << 8)
                | ((buf[offset + 2] & 0xFF) << 16)
                | ((buf[offset + 3] & 0xFF) << 24);
    }

    private static long readU32LE(byte[] buf, int offset) {
        return readS32LE(buf, offset) & 0xFFFFFFFFL;
    }
}
