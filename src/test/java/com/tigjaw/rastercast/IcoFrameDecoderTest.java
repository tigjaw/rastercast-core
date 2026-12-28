package com.tigjaw.rastercast;

import static com.tigjaw.rastercast.TestAssert.assertEquals;
import static com.tigjaw.rastercast.TestAssert.assertThrows;

import com.tigjaw.rastercast.core.RasterCast;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Unit and integration tests for RasterCast's pure-Java {@code IcoFrameDecoder}, exercising
 * PNG frames, 32-bit BGRA and legacy XRGB DIBs, 24-bit BGR DIBs, 8/4/1-bit indexed DIBs with
 * 1-bpp AND masks, multi-frame round-trips, and malformed ICO error handling.
 */
public final class IcoFrameDecoderTest {

    public void runAll() throws Exception {
        testPng256FrameDecodingAndAlpha();
        test32BitBgraDibOddWidthsAndTopDown();
        testLegacy32BitXrgbAndMaskFallback();
        test24BitBgrDibWithAndMask();
        testIndexed8Bit4BitAnd1BitWithAndMask();
        testMultiFrameRoundTripViaWriteIco();
        testCorruptTruncatedAndInvalidInputs();
    }

    private void testPng256FrameDecodingAndAlpha() throws Exception {
        Path tempDir = TestAssert.createTempDir("ico-dec-png");
        try {
            BufferedImage src = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
            // Top-left quadrant: fully transparent (0x00000000)
            // Top-right quadrant: semi-transparent red (alpha=128)
            int semiRed = (128 << 24) | (220 << 16) | (30 << 8) | 40;
            // Bottom-left quadrant: opaque green
            int opaqueGreen = (255 << 24) | (20 << 16) | (190 << 8) | 60;
            // Bottom-right quadrant: opaque blue
            int opaqueBlue = (255 << 24) | (15 << 16) | (90 << 8) | 240;

            for (int y = 0; y < 256; y++) {
                for (int x = 0; x < 256; x++) {
                    if (y < 128 && x >= 128) {
                        src.setRGB(x, y, semiRed);
                    } else if (y >= 128 && x < 128) {
                        src.setRGB(x, y, opaqueGreen);
                    } else if (y >= 128) {
                        src.setRGB(x, y, opaqueBlue);
                    }
                }
            }

            ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
            ImageIO.write(src, "png", pngOut);
            byte[] icoBytes = wrapSingleFrameIco(0, 0, 32, pngOut.toByteArray());

            Path icoPath = tempDir.resolve("png256.ico");
            Files.write(icoPath, icoBytes);

            List<BufferedImage> frames = RasterCast.readAllImages(icoPath);
            assertEquals(1, frames.size(), "PNG ICO frame count");
            BufferedImage decoded = frames.get(0);
            assertEquals(256, decoded.getWidth(), "PNG ICO width");
            assertEquals(256, decoded.getHeight(), "PNG ICO height");
            assertEquals(BufferedImage.TYPE_INT_ARGB, decoded.getType(), "Decoded PNG frame type ARGB");
            assertEquals(0, (decoded.getRGB(10, 10) >>> 24) & 0xFF, "Transparent quadrant alpha");
            assertEquals(semiRed, decoded.getRGB(200, 20), "Semi-transparent quadrant pixel exact");
            assertEquals(opaqueGreen, decoded.getRGB(20, 200), "Opaque green quadrant pixel exact");
            assertEquals(opaqueBlue, decoded.getRGB(200, 200), "Opaque blue quadrant pixel exact");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void test32BitBgraDibOddWidthsAndTopDown() throws Exception {
        Path tempDir = TestAssert.createTempDir("ico-dec-32");
        try {
            // 1. Bottom-up 12x12 and odd 17x17 32-bit BGRA DIBs with transparent, semi-transparent, and opaque pixels
            int[] sizes = {12, 17};
            for (int size : sizes) {
                int[][] pixels = new int[size][size];
                int topLeft = 0x00000000;
                int topRight = (180 << 24) | (240 << 16) | (50 << 8) | 10;
                int bottomLeft = (255 << 24) | (10 << 16) | (200 << 8) | 90;
                int bottomRight = (255 << 24) | (30 << 16) | (60 << 8) | 250;

                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < size; x++) {
                        if (y < size / 2 && x < size / 2) {
                            pixels[y][x] = topLeft;
                        } else if (y < size / 2) {
                            pixels[y][x] = topRight;
                        } else if (x < size / 2) {
                            pixels[y][x] = bottomLeft;
                        } else {
                            pixels[y][x] = bottomRight;
                        }
                    }
                }

                byte[] dibBottomUp = build32BitDib(size, size, pixels, false, null);
                Path pathBottomUp = tempDir.resolve("bgra_" + size + ".ico");
                Files.write(pathBottomUp, wrapSingleFrameIco(size, size, 32, dibBottomUp));

                BufferedImage dec = RasterCast.read(pathBottomUp);
                assertEquals(size, dec.getWidth(), size + "px width");
                assertEquals(size, dec.getHeight(), size + "px height");
                assertEquals(BufferedImage.TYPE_INT_ARGB, dec.getType(), size + "px ARGB type");
                assertEquals(0, (dec.getRGB(0, 0) >>> 24) & 0xFF, size + "px top-left transparent");
                assertEquals(topRight, dec.getRGB(size - 1, 0), size + "px top-right semi-transparent");
                assertEquals(bottomLeft, dec.getRGB(0, size - 1), size + "px bottom-left opaque");
                assertEquals(bottomRight, dec.getRGB(size - 1, size - 1), size + "px bottom-right opaque");

                // Also verify top-down (negative biHeight) orientation
                byte[] dibTopDown = build32BitDib(size, size, pixels, true, null);
                Path pathTopDown = tempDir.resolve("bgra_topdown_" + size + ".ico");
                Files.write(pathTopDown, wrapSingleFrameIco(size, size, 32, dibTopDown));

                BufferedImage decTop = RasterCast.read(pathTopDown);
                assertEquals(topRight, decTop.getRGB(size - 1, 0), size + "px top-down top-right");
                assertEquals(bottomLeft, decTop.getRGB(0, size - 1), size + "px top-down bottom-left");
                assertEquals(bottomRight, decTop.getRGB(size - 1, size - 1), size + "px top-down bottom-right");
            }
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testLegacy32BitXrgbAndMaskFallback() throws Exception {
        Path tempDir = TestAssert.createTempDir("ico-dec-xrgb");
        try {
            int w = 13;
            int h = 9;
            int[][] xrgbPixels = new int[h][w];
            boolean[][] transparentMask = new boolean[h][w];
            int solidRgb = (210 << 16) | (130 << 8) | 45;

            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    // Alpha byte is 0 for EVERY pixel (legacy Windows 32-bit XRGB format)
                    xrgbPixels[y][x] = solidRgb;
                    transparentMask[y][x] = (x < 6);
                }
            }

            byte[] dib = build32BitDib(w, h, xrgbPixels, false, transparentMask);
            Path icoPath = tempDir.resolve("legacy_xrgb.ico");
            Files.write(icoPath, wrapSingleFrameIco(w, h, 32, dib));

            BufferedImage decoded = RasterCast.read(icoPath);
            assertEquals(w, decoded.getWidth(), "Legacy XRGB width");
            assertEquals(h, decoded.getHeight(), "Legacy XRGB height");
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = decoded.getRGB(x, y);
                    if (x < 6) {
                        assertEquals(0, (argb >>> 24) & 0xFF, "Masked XRGB pixel (" + x + "," + y + ") transparent");
                    } else {
                        assertEquals(0xFF000000 | solidRgb, argb, "Unmasked XRGB pixel (" + x + "," + y + ") opaque");
                    }
                }
            }
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void test24BitBgrDibWithAndMask() throws Exception {
        Path tempDir = TestAssert.createTempDir("ico-dec-24");
        try {
            int w = 13; // 13 * 3 = 39 bytes -> DWORD padded to 40 bytes per row
            int h = 11;
            int xorRowStride = ((w * 24 + 31) / 32) * 4;
            int andRowStride = ((w + 31) / 32) * 4;
            byte[] dib = new byte[40 + xorRowStride * h + andRowStride * h];

            putU32LE(dib, 0, 40);
            putU32LE(dib, 4, w);
            putU32LE(dib, 8, h * 2);
            putU16LE(dib, 12, 1);
            putU16LE(dib, 14, 24);
            putU32LE(dib, 16, 0);

            int c0 = (200 << 16) | (40 << 8) | 15;
            int c1 = (20 << 16) | (160 << 8) | 230;
            int xorBase = 40;
            int andBase = 40 + xorRowStride * h;

            for (int y = 0; y < h; y++) {
                int dibRow = h - 1 - y;
                int xorRow = xorBase + dibRow * xorRowStride;
                int andRow = andBase + dibRow * andRowStride;
                for (int x = 0; x < w; x++) {
                    int rgb = ((x + y) % 2 == 0) ? c0 : c1;
                    dib[xorRow + x * 3] = (byte) (rgb & 0xFF);
                    dib[xorRow + x * 3 + 1] = (byte) ((rgb >>> 8) & 0xFF);
                    dib[xorRow + x * 3 + 2] = (byte) ((rgb >>> 16) & 0xFF);

                    if (x == 0 || y == 0) {
                        dib[andRow + (x >>> 3)] |= (byte) (0x80 >>> (x & 7));
                    }
                }
            }

            Path icoPath = tempDir.resolve("bgr24.ico");
            Files.write(icoPath, wrapSingleFrameIco(w, h, 24, dib));

            BufferedImage decoded = RasterCast.read(icoPath);
            assertEquals(w, decoded.getWidth(), "24-bit width");
            assertEquals(h, decoded.getHeight(), "24-bit height");
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int argb = decoded.getRGB(x, y);
                    if (x == 0 || y == 0) {
                        assertEquals(0, (argb >>> 24) & 0xFF, "24-bit masked pixel (" + x + "," + y + ")");
                    } else {
                        int expected = 0xFF000000 | (((x + y) % 2 == 0) ? c0 : c1);
                        assertEquals(expected, argb, "24-bit opaque pixel (" + x + "," + y + ")");
                    }
                }
            }
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testIndexed8Bit4BitAnd1BitWithAndMask() throws Exception {
        Path tempDir = TestAssert.createTempDir("ico-dec-indexed");
        try {
            // --- 8-bit indexed (9x7, custom biClrUsed = 4) ---
            int[] pal8 = {
                    0x112233, 0xCC3322, 0x22AA44, 0x3366EE
            };
            int w8 = 9;
            int h8 = 7;
            byte[] dib8 = buildIndexedDib(w8, h8, 8, pal8, pal8.length,
                    (x, y) -> (x + y * 3) % pal8.length,
                    (x, y) -> (x == 0 && y == 0) || (x == w8 - 1 && y == h8 - 1));
            Path ico8 = tempDir.resolve("idx8.ico");
            Files.write(ico8, wrapSingleFrameIco(w8, h8, 8, dib8));
            BufferedImage dec8 = RasterCast.read(ico8);
            assertEquals(w8, dec8.getWidth(), "8-bit width");
            assertEquals(h8, dec8.getHeight(), "8-bit height");
            for (int y = 0; y < h8; y++) {
                for (int x = 0; x < w8; x++) {
                    boolean masked = (x == 0 && y == 0) || (x == w8 - 1 && y == h8 - 1);
                    if (masked) {
                        assertEquals(0, (dec8.getRGB(x, y) >>> 24) & 0xFF, "8-bit masked (" + x + "," + y + ")");
                    } else {
                        assertEquals(0xFF000000 | pal8[(x + y * 3) % pal8.length], dec8.getRGB(x, y),
                                "8-bit pixel (" + x + "," + y + ")");
                    }
                }
            }

            // --- 4-bit indexed (11x5, biClrUsed = 0 -> full 16-entry palette, MSB-first nibbles) ---
            int[] pal4 = new int[16];
            for (int i = 0; i < 16; i++) {
                pal4[i] = ((i * 17) << 16) | (((15 - i) * 17) << 8) | ((i * 11) & 0xFF);
            }
            int w4 = 11;
            int h4 = 5;
            byte[] dib4 = buildIndexedDib(w4, h4, 4, pal4, 0,
                    (x, y) -> (x * 5 + y) & 0x0F,
                    (x, y) -> y == 2 && (x % 3 == 0));
            Path ico4 = tempDir.resolve("idx4.ico");
            Files.write(ico4, wrapSingleFrameIco(w4, h4, 4, dib4));
            BufferedImage dec4 = RasterCast.read(ico4);
            assertEquals(w4, dec4.getWidth(), "4-bit width");
            assertEquals(h4, dec4.getHeight(), "4-bit height");
            for (int y = 0; y < h4; y++) {
                for (int x = 0; x < w4; x++) {
                    boolean masked = (y == 2 && (x % 3 == 0));
                    if (masked) {
                        assertEquals(0, (dec4.getRGB(x, y) >>> 24) & 0xFF, "4-bit masked (" + x + "," + y + ")");
                    } else {
                        assertEquals(0xFF000000 | pal4[(x * 5 + y) & 0x0F], dec4.getRGB(x, y),
                                "4-bit pixel (" + x + "," + y + ")");
                    }
                }
            }

            // --- 1-bit indexed (13x5, 2-color palette, MSB-first bits) ---
            int[] pal1 = {0x102030, 0xF0E0D0};
            int w1 = 13;
            int h1 = 5;
            byte[] dib1 = buildIndexedDib(w1, h1, 1, pal1, 0,
                    (x, y) -> (x + y) & 1,
                    (x, y) -> x >= 10);
            Path ico1 = tempDir.resolve("idx1.ico");
            Files.write(ico1, wrapSingleFrameIco(w1, h1, 1, dib1));
            BufferedImage dec1 = RasterCast.read(ico1);
            assertEquals(w1, dec1.getWidth(), "1-bit width");
            assertEquals(h1, dec1.getHeight(), "1-bit height");
            for (int y = 0; y < h1; y++) {
                for (int x = 0; x < w1; x++) {
                    if (x >= 10) {
                        assertEquals(0, (dec1.getRGB(x, y) >>> 24) & 0xFF, "1-bit masked (" + x + "," + y + ")");
                    } else {
                        assertEquals(0xFF000000 | pal1[(x + y) & 1], dec1.getRGB(x, y),
                                "1-bit pixel (" + x + "," + y + ")");
                    }
                }
            }
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testMultiFrameRoundTripViaWriteIco() throws Exception {
        Path tempDir = TestAssert.createTempDir("ico-dec-rt");
        try {
            int[] sizes = {16, 24, 32, 48, 64, 128, 256};
            Color[] colors = {
                    new Color(220, 40, 40),
                    new Color(220, 140, 40),
                    new Color(40, 180, 60),
                    new Color(30, 140, 210),
                    new Color(120, 60, 220),
                    new Color(200, 60, 170),
                    new Color(40, 200, 200)
            };
            BufferedImage[] inputs = new BufferedImage[sizes.length];
            for (int i = 0; i < sizes.length; i++) {
                inputs[i] = TestAssert.createTestRgbaImage(sizes[i], sizes[i], colors[i]);
            }

            Path icoPath = tempDir.resolve("multi.ico");
            RasterCast.writeIco(List.of(inputs), icoPath);

            List<BufferedImage> frames = RasterCast.readAllImages(icoPath);
            assertEquals(sizes.length, frames.size(), "Round-trip frame count");
            for (int i = 0; i < sizes.length; i++) {
                BufferedImage frame = frames.get(i);
                int s = sizes[i];
                assertEquals(s, frame.getWidth(), "Round-trip frame " + i + " width");
                assertEquals(s, frame.getHeight(), "Round-trip frame " + i + " height");
                assertEquals(0, (frame.getRGB(0, s / 2) >>> 24) & 0xFF, "Round-trip frame " + s + "px transparent left");
                assertEquals(colors[i].getRGB(), frame.getRGB(s - 1, s / 2), "Round-trip frame " + s + "px opaque right");
            }

            BufferedImage best = RasterCast.read(icoPath);
            assertEquals(256, best.getWidth(), "Best frame selects 256px");
            assertEquals(256, best.getHeight(), "Best frame selects 256px height");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testCorruptTruncatedAndInvalidInputs() throws Exception {
        Path tempDir = TestAssert.createTempDir("ico-dec-bad");
        try {
            // 1. Truncated header (< 6 bytes)
            assertCorruptFails(tempDir, "too_short.ico", new byte[] {0, 0, 1, 0});

            // 2. Non-zero idReserved
            assertCorruptFails(tempDir, "bad_reserved.ico", new byte[] {1, 0, 1, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});

            // 3. Wrong resource type (2 = CUR, not 1 = ICO)
            assertCorruptFails(tempDir, "cur_type.ico", new byte[] {0, 0, 2, 0, 1, 0, 16, 16, 0, 0, 1, 0, 32, 0, 4, 0, 0, 0, 22, 0, 0, 0, 0, 0, 0, 0});

            // 4. Zero entries (idCount = 0)
            assertCorruptFails(tempDir, "zero_count.ico", new byte[] {0, 0, 1, 0, 0, 0});

            // 5. Truncated directory
            assertCorruptFails(tempDir, "trunc_dir.ico", new byte[] {0, 0, 1, 0, 3, 0, 16, 16, 0, 0});

            // 6. Out-of-bounds offset (before directory end)
            byte[] badOffsetLow = new byte[64];
            putU16LE(badOffsetLow, 2, 1);
            putU16LE(badOffsetLow, 4, 1);
            putU32LE(badOffsetLow, 6 + 8, 40);
            putU32LE(badOffsetLow, 6 + 12, 10); // overlaps directory (dir ends at 22)
            assertCorruptFails(tempDir, "bad_offset_low.ico", badOffsetLow);

            // 7. Out-of-bounds unsigned 32-bit offset / overflow
            byte[] badOffsetOverflow = new byte[64];
            putU16LE(badOffsetOverflow, 2, 1);
            putU16LE(badOffsetOverflow, 4, 1);
            putU32LE(badOffsetOverflow, 6 + 8, 40);
            putU32LE(badOffsetOverflow, 6 + 12, 0xFFFFFFF0);
            assertCorruptFails(tempDir, "bad_offset_overflow.ico", badOffsetOverflow);

            // 8. Truncated DIB header (< 40 bytes)
            assertCorruptFails(tempDir, "short_dib.ico", wrapSingleFrameIco(16, 16, 32, new byte[20]));

            // 9. Unsupported compression (BI_RLE8 = 1)
            byte[] rleDib = new byte[40 + 64];
            putU32LE(rleDib, 0, 40);
            putU32LE(rleDib, 4, 4);
            putU32LE(rleDib, 8, 8);
            putU16LE(rleDib, 12, 1);
            putU16LE(rleDib, 14, 8);
            putU32LE(rleDib, 16, 1); // BI_RLE8
            assertCorruptFails(tempDir, "rle_comp.ico", wrapSingleFrameIco(4, 4, 8, rleDib));

            // 10. Unsupported bit depth (16-bpp)
            byte[] bpp16Dib = new byte[40 + 64];
            putU32LE(bpp16Dib, 0, 40);
            putU32LE(bpp16Dib, 4, 4);
            putU32LE(bpp16Dib, 8, 8);
            putU16LE(bpp16Dib, 12, 1);
            putU16LE(bpp16Dib, 14, 16);
            putU32LE(bpp16Dib, 16, 0);
            assertCorruptFails(tempDir, "bpp16.ico", wrapSingleFrameIco(4, 4, 16, bpp16Dib));

            // 11. Truncated XOR pixel payload
            byte[] truncXor = new byte[40 + 16]; // 4x4x32bpp needs 64 bytes XOR
            putU32LE(truncXor, 0, 40);
            putU32LE(truncXor, 4, 4);
            putU32LE(truncXor, 8, 8);
            putU16LE(truncXor, 12, 1);
            putU16LE(truncXor, 14, 32);
            putU32LE(truncXor, 16, 0);
            assertCorruptFails(tempDir, "trunc_xor.ico", wrapSingleFrameIco(4, 4, 32, truncXor));

            // 12. Out-of-bounds palette index in 8-bit indexed DIB
            byte[] badPalIdx = buildIndexedDib(4, 4, 8, new int[] {0xFF0000, 0x00FF00}, 2,
                    (x, y) -> 5, // index 5 >= palette length 2
                    (x, y) -> false);
            assertCorruptFails(tempDir, "bad_palette_index.ico", wrapSingleFrameIco(4, 4, 8, badPalIdx));

            // 13. Corrupt PNG payload (valid 8-byte PNG signature followed by garbage)
            byte[] badPng = {
                    (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                    0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52, 0x7F, 0x7F
            };
            assertCorruptFails(tempDir, "corrupt_png.ico", wrapSingleFrameIco(0, 0, 32, badPng));
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private static void assertCorruptFails(Path dir, String name, byte[] bytes) throws IOException {
        Path file = dir.resolve(name);
        Files.write(file, bytes);
        assertThrows(IOException.class, () -> RasterCast.readAllImages(file),
                "Corrupt ICO '" + name + "' must throw IOException");
    }

    private static byte[] wrapSingleFrameIco(int dirWidth, int dirHeight, int bpp, byte[] payload) {
        byte[] ico = new byte[6 + 16 + payload.length];
        putU16LE(ico, 0, 0);
        putU16LE(ico, 2, 1);
        putU16LE(ico, 4, 1);

        ico[6] = (byte) (dirWidth & 0xFF);
        ico[7] = (byte) (dirHeight & 0xFF);
        ico[8] = 0;
        ico[9] = 0;
        putU16LE(ico, 10, 1);
        putU16LE(ico, 12, bpp);
        putU32LE(ico, 14, payload.length);
        putU32LE(ico, 18, 22);
        System.arraycopy(payload, 0, ico, 22, payload.length);
        return ico;
    }

    private static byte[] build32BitDib(
            int width,
            int height,
            int[][] argbPixels,
            boolean topDown,
            boolean[][] transparentMask) {
        int xorRowStride = width * 4;
        int andRowStride = ((width + 31) / 32) * 4;
        byte[] dib = new byte[40 + xorRowStride * height + andRowStride * height];

        putU32LE(dib, 0, 40);
        putU32LE(dib, 4, width);
        putU32LE(dib, 8, topDown ? -(height * 2) : (height * 2));
        putU16LE(dib, 12, 1);
        putU16LE(dib, 14, 32);
        putU32LE(dib, 16, 0);

        int xorBase = 40;
        int andBase = 40 + xorRowStride * height;
        for (int y = 0; y < height; y++) {
            int dibRow = topDown ? y : (height - 1 - y);
            int xorRow = xorBase + dibRow * xorRowStride;
            int andRow = andBase + dibRow * andRowStride;
            for (int x = 0; x < width; x++) {
                int p = argbPixels[y][x];
                dib[xorRow + x * 4] = (byte) (p & 0xFF);
                dib[xorRow + x * 4 + 1] = (byte) ((p >>> 8) & 0xFF);
                dib[xorRow + x * 4 + 2] = (byte) ((p >>> 16) & 0xFF);
                dib[xorRow + x * 4 + 3] = (byte) ((p >>> 24) & 0xFF);

                boolean masked = transparentMask != null
                        ? transparentMask[y][x]
                        : (((p >>> 24) & 0xFF) == 0);
                if (masked) {
                    dib[andRow + (x >>> 3)] |= (byte) (0x80 >>> (x & 7));
                }
            }
        }
        return dib;
    }

    private static byte[] buildIndexedDib(
            int width,
            int height,
            int bpp,
            int[] paletteRgb,
            int biClrUsed,
            PixelIndexFn pixelFn,
            PixelMaskFn maskFn) {
        int paletteBytes = paletteRgb.length * 4;
        int xorRowStride = ((width * bpp + 31) / 32) * 4;
        int andRowStride = ((width + 31) / 32) * 4;
        byte[] dib = new byte[40 + paletteBytes + xorRowStride * height + andRowStride * height];

        putU32LE(dib, 0, 40);
        putU32LE(dib, 4, width);
        putU32LE(dib, 8, height * 2);
        putU16LE(dib, 12, 1);
        putU16LE(dib, 14, bpp);
        putU32LE(dib, 16, 0);
        putU32LE(dib, 32, biClrUsed);

        int palOffset = 40;
        for (int i = 0; i < paletteRgb.length; i++) {
            int rgb = paletteRgb[i];
            dib[palOffset + i * 4] = (byte) (rgb & 0xFF);
            dib[palOffset + i * 4 + 1] = (byte) ((rgb >>> 8) & 0xFF);
            dib[palOffset + i * 4 + 2] = (byte) ((rgb >>> 16) & 0xFF);
            dib[palOffset + i * 4 + 3] = 0;
        }

        int xorBase = 40 + paletteBytes;
        int andBase = xorBase + xorRowStride * height;
        for (int y = 0; y < height; y++) {
            int dibRow = height - 1 - y;
            int xorRow = xorBase + dibRow * xorRowStride;
            int andRow = andBase + dibRow * andRowStride;
            for (int x = 0; x < width; x++) {
                int idx = pixelFn.indexAt(x, y);
                if (bpp == 8) {
                    dib[xorRow + x] = (byte) (idx & 0xFF);
                } else if (bpp == 4) {
                    if ((x & 1) == 0) {
                        dib[xorRow + (x >>> 1)] |= (byte) ((idx & 0x0F) << 4);
                    } else {
                        dib[xorRow + (x >>> 1)] |= (byte) (idx & 0x0F);
                    }
                } else if (bpp == 1) {
                    if ((idx & 1) != 0) {
                        dib[xorRow + (x >>> 3)] |= (byte) (0x80 >>> (x & 7));
                    }
                }
                if (maskFn.isTransparent(x, y)) {
                    dib[andRow + (x >>> 3)] |= (byte) (0x80 >>> (x & 7));
                }
            }
        }
        return dib;
    }

    private static void putU16LE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
    }

    private static void putU32LE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }

    @FunctionalInterface
    private interface PixelIndexFn {
        int indexAt(int x, int y);
    }

    @FunctionalInterface
    private interface PixelMaskFn {
        boolean isTransparent(int x, int y);
    }
}
