package com.tigjaw.rastercast.core;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.imageio.ImageIO;

/**
 * Package-private hybrid Windows ICO frame and directory encoder.
 * <p>
 * Encodes 256px frames as PNG (per Windows Vista+ ICO specification) and frames smaller than
 * 256px as 32-bit BGRA ICO DIBs (40-byte {@code BITMAPINFOHEADER} with {@code biHeight = 2 * h},
 * bottom-up XOR BGRA pixels, and DWORD-aligned 1-bpp AND transparency mask).
 */
final class IcoFrameEncoder {

    private static final int BITMAP_INFO_HEADER_SIZE = 40;
    private static final int ICONDIR_SIZE = 6;
    private static final int ICONDIRENTRY_SIZE = 16;
    private static final int GRPICONDIRENTRY_SIZE = 14;
    private static final int MAX_RESOURCE_ID = 65535;

    private IcoFrameEncoder() {
    }

    static final class EncodedFrame {
        private final int width;
        private final int height;
        private final boolean pngEncoded;
        private final byte[] payload;

        EncodedFrame(int width, int height, boolean pngEncoded, byte[] payload) {
            this.width = width;
            this.height = height;
            this.pngEncoded = pngEncoded;
            this.payload = payload;
        }

        int width() {
            return width;
        }

        int height() {
            return height;
        }

        boolean isPngEncoded() {
            return pngEncoded;
        }

        byte[] payload() {
            return payload;
        }

        int directoryWidthByte() {
            return width == ImageProcessor.MAX_ICO_DIMENSION ? 0 : width;
        }

        int directoryHeightByte() {
            return height == ImageProcessor.MAX_ICO_DIMENSION ? 0 : height;
        }
    }

    /**
     * Raw icon frame preserving exact directory header bytes and {@code RT_ICON} payload bytes
     * for lossless library-to-{@code .ico} and library-to-{@code .dll} passthrough.
     */
    static final class RawIconFrame {
        private final int rawWidthByte;
        private final int rawHeightByte;
        private final int colorCountByte;
        private final int reservedByte;
        private final int planes;
        private final int bitCount;
        private final byte[] payload;

        RawIconFrame(
                int rawWidthByte,
                int rawHeightByte,
                int colorCountByte,
                int reservedByte,
                int planes,
                int bitCount,
                byte[] payload) {
            this.rawWidthByte = rawWidthByte & 0xFF;
            this.rawHeightByte = rawHeightByte & 0xFF;
            this.colorCountByte = colorCountByte & 0xFF;
            this.reservedByte = reservedByte & 0xFF;
            this.planes = planes & 0xFFFF;
            this.bitCount = bitCount & 0xFFFF;
            this.payload = Objects.requireNonNull(payload, "payload must not be null");
        }

        int rawWidthByte() {
            return rawWidthByte;
        }

        int rawHeightByte() {
            return rawHeightByte;
        }

        int colorCountByte() {
            return colorCountByte;
        }

        int reservedByte() {
            return reservedByte;
        }

        int planes() {
            return planes;
        }

        int bitCount() {
            return bitCount;
        }

        byte[] payload() {
            return payload;
        }
    }

    /**
     * Assembles raw {@code RT_ICON} payloads into a standalone {@code .ico} file without
     * re-encoding image data.
     */
    static byte[] assembleRawIcoFile(List<RawIconFrame> frames) {
        Objects.requireNonNull(frames, "frames must not be null");
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("ICO frame list must not be empty");
        }
        if (frames.size() > MAX_RESOURCE_ID) {
            throw new IllegalArgumentException("Too many ICO frames: " + frames.size());
        }

        int count = frames.size();
        int headerAndDirSize = ICONDIR_SIZE + count * ICONDIRENTRY_SIZE;
        long totalSizeLong = headerAndDirSize;
        for (RawIconFrame frame : frames) {
            totalSizeLong += frame.payload().length;
        }
        if (totalSizeLong > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("ICO file exceeds maximum supported byte size");
        }

        byte[] out = new byte[(int) totalSizeLong];
        putU16LE(out, 0, 0);     // idReserved
        putU16LE(out, 2, 1);     // idType (1 = ICO)
        putU16LE(out, 4, count); // idCount

        int entryOffset = ICONDIR_SIZE;
        int dataOffset = headerAndDirSize;
        for (RawIconFrame frame : frames) {
            byte[] payload = frame.payload();
            out[entryOffset] = (byte) frame.rawWidthByte();
            out[entryOffset + 1] = (byte) frame.rawHeightByte();
            out[entryOffset + 2] = (byte) frame.colorCountByte();
            out[entryOffset + 3] = (byte) frame.reservedByte();
            putU16LE(out, entryOffset + 4, frame.planes());
            putU16LE(out, entryOffset + 6, frame.bitCount());
            putU32LE(out, entryOffset + 8, payload.length);
            putU32LE(out, entryOffset + 12, dataOffset);

            System.arraycopy(payload, 0, out, dataOffset, payload.length);
            entryOffset += ICONDIRENTRY_SIZE;
            dataOffset += payload.length;
        }
        return out;
    }

    /**
     * Serializes an {@code RT_GROUP_ICON} resource payload referencing raw {@code RT_ICON} frames
     * without re-encoding image data.
     */
    static byte[] encodeRawGroupIconResource(List<RawIconFrame> frames, int[] rtIconIds) {
        Objects.requireNonNull(frames, "frames must not be null");
        Objects.requireNonNull(rtIconIds, "rtIconIds must not be null");
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("Group icon frame list must not be empty");
        }
        if (frames.size() > MAX_RESOURCE_ID) {
            throw new IllegalArgumentException("Too many group icon frames: " + frames.size());
        }
        if (frames.size() != rtIconIds.length) {
            throw new IllegalArgumentException("frames.size() must match rtIconIds.length");
        }

        int count = frames.size();
        byte[] out = new byte[ICONDIR_SIZE + count * GRPICONDIRENTRY_SIZE];
        putU16LE(out, 0, 0);     // idReserved
        putU16LE(out, 2, 1);     // idType (1 = ICO)
        putU16LE(out, 4, count); // idCount

        int entryOffset = ICONDIR_SIZE;
        for (int i = 0; i < count; i++) {
            int rtIconId = rtIconIds[i];
            if (rtIconId <= 0 || rtIconId > MAX_RESOURCE_ID) {
                throw new IllegalArgumentException("RT_ICON resource ID out of uint16 range: " + rtIconId);
            }
            RawIconFrame frame = frames.get(i);
            out[entryOffset] = (byte) frame.rawWidthByte();
            out[entryOffset + 1] = (byte) frame.rawHeightByte();
            out[entryOffset + 2] = (byte) frame.colorCountByte();
            out[entryOffset + 3] = (byte) frame.reservedByte();
            putU16LE(out, entryOffset + 4, frame.planes());
            putU16LE(out, entryOffset + 6, frame.bitCount());
            putU32LE(out, entryOffset + 8, frame.payload().length);
            putU16LE(out, entryOffset + 12, rtIconId);
            entryOffset += GRPICONDIRENTRY_SIZE;
        }
        return out;
    }

    static List<EncodedFrame> encodeFrames(List<BufferedImage> images) throws IOException {
        Objects.requireNonNull(images, "images must not be null");
        if (images.isEmpty()) {
            throw new IllegalArgumentException("ICO frame list must not be empty");
        }
        if (images.size() > MAX_RESOURCE_ID) {
            throw new IllegalArgumentException("Too many ICO frames: " + images.size());
        }

        List<EncodedFrame> encoded = new ArrayList<>(images.size());
        for (int i = 0; i < images.size(); i++) {
            BufferedImage frame = images.get(i);
            if (frame == null) {
                throw new IllegalArgumentException("ICO frame at index " + i + " must not be null");
            }
            encoded.add(encodeFrame(frame));
        }
        return encoded;
    }

    static EncodedFrame encodeFrame(BufferedImage image) throws IOException {
        Objects.requireNonNull(image, "image must not be null");
        int width = image.getWidth();
        int height = image.getHeight();
        if (width <= 0 || height <= 0
                || width > ImageProcessor.MAX_ICO_DIMENSION
                || height > ImageProcessor.MAX_ICO_DIMENSION) {
            throw new IllegalArgumentException(
                    "ICO frame dimensions " + width + "x" + height
                            + " must be within 1.." + ImageProcessor.MAX_ICO_DIMENSION);
        }

        BufferedImage argb = ImageProcessor.toArgb(image);
        if (width == ImageProcessor.MAX_ICO_DIMENSION || height == ImageProcessor.MAX_ICO_DIMENSION) {
            return new EncodedFrame(width, height, true, encodePngFrame(argb));
        }
        return new EncodedFrame(width, height, false, encodeDibFrame(argb));
    }

    /**
     * Serializes a complete standalone {@code .ico} file ({@code ICONDIR} + {@code ICONDIRENTRY[]}
     * + image payloads).
     */
    static byte[] encodeIcoFile(List<EncodedFrame> frames) {
        Objects.requireNonNull(frames, "frames must not be null");
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("ICO frame list must not be empty");
        }
        if (frames.size() > MAX_RESOURCE_ID) {
            throw new IllegalArgumentException("Too many ICO frames: " + frames.size());
        }

        int count = frames.size();
        int headerAndDirSize = ICONDIR_SIZE + count * ICONDIRENTRY_SIZE;
        long totalSizeLong = headerAndDirSize;
        for (EncodedFrame frame : frames) {
            totalSizeLong += frame.payload().length;
        }
        if (totalSizeLong > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("ICO file exceeds maximum supported byte size");
        }

        byte[] out = new byte[(int) totalSizeLong];
        // ICONDIR
        putU16LE(out, 0, 0);     // idReserved
        putU16LE(out, 2, 1);     // idType (1 = ICO)
        putU16LE(out, 4, count); // idCount

        int entryOffset = ICONDIR_SIZE;
        int dataOffset = headerAndDirSize;
        for (EncodedFrame frame : frames) {
            byte[] payload = frame.payload();
            out[entryOffset] = (byte) frame.directoryWidthByte();
            out[entryOffset + 1] = (byte) frame.directoryHeightByte();
            out[entryOffset + 2] = 0; // bColorCount (0 for 32bpp)
            out[entryOffset + 3] = 0; // bReserved
            putU16LE(out, entryOffset + 4, 1);              // wPlanes
            putU16LE(out, entryOffset + 6, 32);             // wBitCount
            putU32LE(out, entryOffset + 8, payload.length); // dwBytesInRes
            putU32LE(out, entryOffset + 12, dataOffset);    // dwImageOffset

            System.arraycopy(payload, 0, out, dataOffset, payload.length);
            entryOffset += ICONDIRENTRY_SIZE;
            dataOffset += payload.length;
        }
        return out;
    }

    /**
     * Serializes an {@code RT_GROUP_ICON} resource payload ({@code GRPICONDIR} + 14-byte
     * {@code GRPICONDIRENTRY[]} referencing integer {@code RT_ICON} resource IDs).
     */
    static byte[] encodeGroupIconResource(List<EncodedFrame> frames, int[] rtIconIds) {
        Objects.requireNonNull(frames, "frames must not be null");
        Objects.requireNonNull(rtIconIds, "rtIconIds must not be null");
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("Group icon frame list must not be empty");
        }
        if (frames.size() > MAX_RESOURCE_ID) {
            throw new IllegalArgumentException("Too many group icon frames: " + frames.size());
        }
        if (frames.size() != rtIconIds.length) {
            throw new IllegalArgumentException("frames.size() must match rtIconIds.length");
        }

        int count = frames.size();
        byte[] out = new byte[ICONDIR_SIZE + count * GRPICONDIRENTRY_SIZE];
        // GRPICONDIR
        putU16LE(out, 0, 0);     // idReserved
        putU16LE(out, 2, 1);     // idType (1 = ICO)
        putU16LE(out, 4, count); // idCount

        int entryOffset = ICONDIR_SIZE;
        for (int i = 0; i < count; i++) {
            int rtIconId = rtIconIds[i];
            if (rtIconId <= 0 || rtIconId > MAX_RESOURCE_ID) {
                throw new IllegalArgumentException("RT_ICON resource ID out of uint16 range: " + rtIconId);
            }
            EncodedFrame frame = frames.get(i);
            out[entryOffset] = (byte) frame.directoryWidthByte();
            out[entryOffset + 1] = (byte) frame.directoryHeightByte();
            out[entryOffset + 2] = 0; // bColorCount
            out[entryOffset + 3] = 0; // bReserved
            putU16LE(out, entryOffset + 4, 1);                      // wPlanes
            putU16LE(out, entryOffset + 6, 32);                     // wBitCount
            putU32LE(out, entryOffset + 8, frame.payload().length); // dwBytesInRes
            putU16LE(out, entryOffset + 12, rtIconId);              // nID (uint16)
            entryOffset += GRPICONDIRENTRY_SIZE;
        }
        return out;
    }

    private static byte[] encodePngFrame(BufferedImage argb) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(4096);
        boolean written;
        try {
            written = ImageIO.write(argb, "png", baos);
        } catch (RuntimeException ex) {
            throw new IOException("Failed to encode PNG ICO frame", ex);
        }
        if (!written || baos.size() == 0) {
            throw new IOException("PNG encoder produced no bytes for ICO frame");
        }
        return baos.toByteArray();
    }

    private static byte[] encodeDibFrame(BufferedImage argb) {
        int width = argb.getWidth();
        int height = argb.getHeight();
        int xorRowBytes = width * 4;
        int xorSize = xorRowBytes * height;
        int andRowBytes = ((width + 31) / 32) * 4;
        int andSize = andRowBytes * height;
        int totalSize = BITMAP_INFO_HEADER_SIZE + xorSize + andSize;

        byte[] dib = new byte[totalSize];
        // BITMAPINFOHEADER (40 bytes, little-endian)
        putU32LE(dib, 0, BITMAP_INFO_HEADER_SIZE); // biSize
        putU32LE(dib, 4, width);                   // biWidth
        putU32LE(dib, 8, height * 2);              // biHeight (XOR + AND)
        putU16LE(dib, 12, 1);                      // biPlanes
        putU16LE(dib, 14, 32);                     // biBitCount
        putU32LE(dib, 16, 0);                      // biCompression (BI_RGB)
        putU32LE(dib, 20, xorSize + andSize);      // biSizeImage
        // biXPelsPerMeter, biYPelsPerMeter, biClrUsed, biClrImportant remain 0

        // XOR bitmap: bottom-up BGRA
        int xorOffset = BITMAP_INFO_HEADER_SIZE;
        for (int y = height - 1; y >= 0; y--) {
            for (int x = 0; x < width; x++) {
                int pixel = argb.getRGB(x, y);
                int a = (pixel >>> 24) & 0xFF;
                if (a == 0) {
                    // Zero RGB for fully transparent pixels to avoid halos
                    xorOffset += 4;
                } else {
                    dib[xorOffset++] = (byte) (pixel & 0xFF);         // B
                    dib[xorOffset++] = (byte) ((pixel >>> 8) & 0xFF); // G
                    dib[xorOffset++] = (byte) ((pixel >>> 16) & 0xFF);// R
                    dib[xorOffset++] = (byte) a;                      // A
                }
            }
        }

        // AND mask: bottom-up 1-bpp MSB-first, bit = 1 where alpha == 0
        int andOffset = BITMAP_INFO_HEADER_SIZE + xorSize;
        for (int y = height - 1; y >= 0; y--) {
            int rowStart = andOffset;
            for (int x = 0; x < width; x++) {
                int a = (argb.getRGB(x, y) >>> 24) & 0xFF;
                if (a == 0) {
                    dib[rowStart + (x >>> 3)] |= (byte) (0x80 >>> (x & 7));
                }
            }
            andOffset += andRowBytes;
        }

        return dib;
    }

    static void putU16LE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
    }

    static void putU32LE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }
}
