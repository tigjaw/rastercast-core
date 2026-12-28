package com.tigjaw.rastercast;

import static com.tigjaw.rastercast.TestAssert.assertEquals;
import static com.tigjaw.rastercast.TestAssert.assertFalse;
import static com.tigjaw.rastercast.TestAssert.assertNotNull;
import static com.tigjaw.rastercast.TestAssert.assertThrows;
import static com.tigjaw.rastercast.TestAssert.assertTrue;

import com.tigjaw.rastercast.core.BatchConversionResult;
import com.tigjaw.rastercast.core.ConflictPolicy;
import com.tigjaw.rastercast.core.ConversionOptions;
import com.tigjaw.rastercast.core.ConversionResult;
import com.tigjaw.rastercast.core.ConversionStatus;
import com.tigjaw.rastercast.core.IcoOversizePolicy;
import com.tigjaw.rastercast.core.ImageFormat;
import com.tigjaw.rastercast.core.RasterCast;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

/**
 * Integration tests covering the full 6x6 conversion matrix, ICO handling, same-file protection,
 * safe deletion, conflict policies, path resolution, and cooperative batch cancellation.
 */
public final class RasterCastConversionTest {

    public void runAll() throws Exception {
        testFullSixBySixConversionMatrix();
        testTransparentPngToJpgAndBmpFlattening();
        testMultiFrameIcoReadAndSelection();
        testIcoOversizePolicies();
        testSameFileProtectionWithAndWithoutDelete();
        testInPlaceAliasAndCrossDirectoryConversion();
        testExplicitOutputSameFileDifferentFormat();
        testMissingFileDirectoryAndCorruptIcoFailCleanly();
        testSafeDeletionOnMixedBatch();
        testConflictPolicies();
        testAliasExtensions();
        testRelativeNullParentPathResolution();
        testCooperativeBatchCancellation();
    }

    private void testFullSixBySixConversionMatrix() throws Exception {
        Path tempDir = TestAssert.createTempDir("matrix");
        try {
            // Seed one valid 48x32 source image for every supported format
            Path seedPng = tempDir.resolve("seed.png");
            ImageIO.write(TestAssert.createTestRgbaImage(48, 32, new Color(30, 120, 220)), "png", seedPng.toFile());

            List<Path> sources = new ArrayList<>();
            for (ImageFormat srcFmt : ImageFormat.values()) {
                Path srcDir = tempDir.resolve("src_" + srcFmt.primaryExtension());
                Files.createDirectories(srcDir);
                Path srcPath = srcDir.resolve("sample." + srcFmt.primaryExtension());
                if (srcFmt == ImageFormat.PNG) {
                    Files.copy(seedPng, srcPath);
                } else {
                    ConversionResult prep = RasterCast.convert(
                            seedPng,
                            srcPath,
                            ConversionOptions.builder(srcFmt).build());
                    assertEquals(ConversionStatus.CONVERTED, prep.status(),
                            "Seed creation for " + srcFmt + " failed: " + prep.message());
                }
                sources.add(srcPath);
            }

            // Convert every source format to every target format
            for (int i = 0; i < ImageFormat.values().length; i++) {
                ImageFormat srcFmt = ImageFormat.values()[i];
                Path srcPath = sources.get(i);

                for (ImageFormat dstFmt : ImageFormat.values()) {
                    Path outDir = tempDir.resolve("out_" + srcFmt.primaryExtension() + "_to_" + dstFmt.primaryExtension());
                    Files.createDirectories(outDir);

                    ConversionOptions options = ConversionOptions.builder(dstFmt)
                            .outputDirectory(outDir)
                            .build();
                    ConversionResult result = RasterCast.convert(srcPath, options);
                    assertEquals(ConversionStatus.CONVERTED, result.status(),
                            "Conversion " + srcFmt + " -> " + dstFmt + " failed: " + result.message());
                    assertNotNull(result.outputPath(), "Output path for " + srcFmt + " -> " + dstFmt);
                    assertTrue(Files.exists(result.outputPath()), "Output file exists");
                    assertTrue(Files.size(result.outputPath()) > 0, "Output file non-empty");

                    BufferedImage decoded = RasterCast.read(result.outputPath());
                    assertEquals(48, decoded.getWidth(), "Decoded width for " + srcFmt + " -> " + dstFmt);
                    assertEquals(32, decoded.getHeight(), "Decoded height for " + srcFmt + " -> " + dstFmt);

                    // Verify zero leftover temp files in outDir
                    try (var stream = Files.list(outDir)) {
                        long tempCount = stream
                                .filter(p -> p.getFileName().toString().startsWith(".rastercast-"))
                                .count();
                        assertEquals(0L, tempCount, "No leftover temp files in " + outDir);
                    }
                }
            }
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testTransparentPngToJpgAndBmpFlattening() throws Exception {
        Path tempDir = TestAssert.createTempDir("flatten");
        try {
            Path png = tempDir.resolve("alpha.png");
            ImageIO.write(TestAssert.createTestRgbaImage(40, 20, new Color(20, 40, 200)), "png", png.toFile());

            ConversionResult jpgRes = RasterCast.convert(
                    png,
                    ConversionOptions.builder(ImageFormat.JPG)
                            .alphaBackground(Color.WHITE)
                            .build());
            assertEquals(ConversionStatus.CONVERTED, jpgRes.status(), "PNG -> JPG status");
            BufferedImage jpg = RasterCast.read(jpgRes.outputPath());
            Color leftJpg = new Color(jpg.getRGB(4, 10));
            assertTrue(leftJpg.getRed() > 240 && leftJpg.getGreen() > 240 && leftJpg.getBlue() > 240,
                    "Transparent region flattened to near-white in JPG, got " + leftJpg);

            ConversionResult bmpRes = RasterCast.convert(
                    png,
                    ConversionOptions.builder(ImageFormat.BMP)
                            .alphaBackground(Color.YELLOW)
                            .build());
            assertEquals(ConversionStatus.CONVERTED, bmpRes.status(), "PNG -> BMP status");
            BufferedImage bmp = RasterCast.read(bmpRes.outputPath());
            assertEquals(Color.YELLOW.getRGB(), bmp.getRGB(4, 10),
                    "Transparent region flattened to exact yellow in BMP");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testMultiFrameIcoReadAndSelection() throws Exception {
        Path tempDir = TestAssert.createTempDir("multi-ico");
        try {
            List<BufferedImage> frames = List.of(
                    TestAssert.createTestRgbaImage(16, 16, Color.RED),
                    TestAssert.createTestRgbaImage(32, 32, Color.GREEN),
                    TestAssert.createTestRgbaImage(256, 256, Color.BLUE),
                    TestAssert.createTestRgbaImage(64, 64, Color.ORANGE));

            Path icoPath = tempDir.resolve("app.ico");
            RasterCast.writeIco(frames, icoPath);

            List<BufferedImage> readBack = RasterCast.readAllImages(icoPath);
            assertEquals(4, readBack.size(), "Multi-frame ICO frame count");

            BufferedImage best = RasterCast.read(icoPath);
            assertEquals(256, best.getWidth(), "Selected largest ICO frame width");
            assertEquals(256, best.getHeight(), "Selected largest ICO frame height");

            // Converting multi-frame ICO to PNG should use the 256x256 frame
            ConversionResult toPng = RasterCast.convert(icoPath, ImageFormat.PNG);
            assertEquals(ConversionStatus.CONVERTED, toPng.status(), "Multi-frame ICO -> PNG status");
            BufferedImage pngImg = RasterCast.read(toPng.outputPath());
            assertEquals(256, pngImg.getWidth(), "Converted PNG width from largest ICO frame");
            assertEquals(256, pngImg.getHeight(), "Converted PNG height from largest ICO frame");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testIcoOversizePolicies() throws Exception {
        Path tempDir = TestAssert.createTempDir("ico-oversize");
        try {
            Path bigPng = tempDir.resolve("banner.png");
            ImageIO.write(TestAssert.createTestRgbaImage(600, 300, Color.MAGENTA), "png", bigPng.toFile());

            // Policy: REJECT
            ConversionResult rejected = RasterCast.convert(
                    bigPng,
                    ConversionOptions.builder(ImageFormat.ICO)
                            .icoOversizePolicy(IcoOversizePolicy.REJECT)
                            .build());
            assertEquals(ConversionStatus.FAILED, rejected.status(), "Oversize ICO rejected");
            assertFalse(Files.exists(tempDir.resolve("banner.ico")), "Rejected ICO writes no file");
            assertTrue(Files.exists(bigPng), "Original intact after reject");

            // Policy: SCALE_DOWN_TO_FIT
            ConversionResult scaled = RasterCast.convert(
                    bigPng,
                    ConversionOptions.builder(ImageFormat.ICO)
                            .icoOversizePolicy(IcoOversizePolicy.SCALE_DOWN_TO_FIT)
                            .build());
            assertEquals(ConversionStatus.CONVERTED, scaled.status(), "Oversize ICO scaled down");
            assertTrue(scaled.message().contains("256x128"), "Message reports scaled dimensions: " + scaled.message());
            BufferedImage decodedIco = RasterCast.read(scaled.outputPath());
            assertEquals(256, decodedIco.getWidth(), "Scaled ICO width");
            assertEquals(128, decodedIco.getHeight(), "Scaled ICO proportional height");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testSameFileProtectionWithAndWithoutDelete() throws Exception {
        Path tempDir = TestAssert.createTempDir("same-file");
        try {
            Path original = tempDir.resolve("hero.png");
            ImageIO.write(TestAssert.createSolidRgbImage(32, 32, Color.CYAN), "png", original.toFile());
            byte[] originalBytes = Files.readAllBytes(original);

            // Same format, deleteOriginals = false
            ConversionResult skipNoDel = RasterCast.convert(
                    original,
                    ConversionOptions.builder(ImageFormat.PNG).deleteOriginals(false).build());
            assertEquals(ConversionStatus.SKIPPED, skipNoDel.status(), "Same file skipped (no delete)");
            assertFalse(skipNoDel.originalDeleted(), "Original not deleted");
            assertFalse(Files.exists(tempDir.resolve("hero (1).png")), "No duplicate created on same-file skip");

            // Same format, deleteOriginals = true — MUST NEVER DELETE OR OVERWRITE!
            ConversionResult skipWithDel = RasterCast.convert(
                    original,
                    ConversionOptions.builder(ImageFormat.PNG).deleteOriginals(true).build());
            assertEquals(ConversionStatus.SKIPPED, skipWithDel.status(), "Same file skipped (delete requested)");
            assertFalse(skipWithDel.originalDeleted(), "Original NEVER deleted on same-file skip");
            assertTrue(Files.exists(original), "Original file still exists");
            assertTrue(Arrays.equals(originalBytes, Files.readAllBytes(original)), "Original bytes unchanged");

            // Uppercase filename (e.g. PHOTO.PNG -> PNG) with deleteOriginals = true
            Path upperCase = tempDir.resolve("PHOTO.PNG");
            ImageIO.write(TestAssert.createSolidRgbImage(32, 32, Color.BLUE), "png", upperCase.toFile());
            byte[] upperBytes = Files.readAllBytes(upperCase);
            ConversionResult skipUpper = RasterCast.convert(
                    upperCase,
                    ConversionOptions.builder(ImageFormat.PNG).deleteOriginals(true).build());
            assertEquals(ConversionStatus.SKIPPED, skipUpper.status(), "Uppercase same-format skipped");
            assertFalse(skipUpper.originalDeleted(), "Uppercase original preserved");
            assertTrue(Files.exists(upperCase), "Uppercase file still exists");
            assertTrue(Arrays.equals(upperBytes, Files.readAllBytes(upperCase)), "Uppercase bytes unchanged");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testInPlaceAliasAndCrossDirectoryConversion() throws Exception {
        Path tempDir = TestAssert.createTempDir("alias-inplace");
        try {
            Path jpegFile = tempDir.resolve("holiday.jpeg");
            ImageIO.write(TestAssert.createSolidRgbImage(28, 28, Color.GREEN), "jpg", jpegFile.toFile());
            byte[] jpegBytes = Files.readAllBytes(jpegFile);

            Path tiffFile = tempDir.resolve("document.tiff");
            ImageIO.write(TestAssert.createSolidRgbImage(28, 28, Color.ORANGE), "tif", tiffFile.toFile());
            byte[] tiffBytes = Files.readAllBytes(tiffFile);

            // In-place .jpeg -> JPG with deleteOriginals = true MUST SKIP and preserve original
            ConversionResult jpegInPlace = RasterCast.convert(
                    jpegFile,
                    ConversionOptions.builder(ImageFormat.JPG).deleteOriginals(true).build());
            assertEquals(ConversionStatus.SKIPPED, jpegInPlace.status(), "In-place .jpeg -> JPG skipped");
            assertFalse(jpegInPlace.originalDeleted(), ".jpeg original not deleted");
            assertTrue(Files.exists(jpegFile), ".jpeg original still exists");
            assertFalse(Files.exists(tempDir.resolve("holiday.jpg")), "No redundant .jpg created in-place");
            assertTrue(Arrays.equals(jpegBytes, Files.readAllBytes(jpegFile)), ".jpeg bytes unchanged");

            // In-place .tiff -> TIF with deleteOriginals = true MUST SKIP and preserve original
            ConversionResult tiffInPlace = RasterCast.convert(
                    tiffFile,
                    ConversionOptions.builder(ImageFormat.TIF).deleteOriginals(true).build());
            assertEquals(ConversionStatus.SKIPPED, tiffInPlace.status(), "In-place .tiff -> TIF skipped");
            assertFalse(tiffInPlace.originalDeleted(), ".tiff original not deleted");
            assertTrue(Files.exists(tiffFile), ".tiff original still exists");
            assertFalse(Files.exists(tempDir.resolve("document.tif")), "No redundant .tif created in-place");
            assertTrue(Arrays.equals(tiffBytes, Files.readAllBytes(tiffFile)), ".tiff bytes unchanged");

            // Cross-directory .jpeg -> JPG into a separate outputDirectory MUST CONVERT cleanly
            Path exportDir = tempDir.resolve("exports");
            Files.createDirectories(exportDir);
            ConversionResult crossDir = RasterCast.convert(
                    jpegFile,
                    ConversionOptions.builder(ImageFormat.JPG)
                            .outputDirectory(exportDir)
                            .deleteOriginals(false)
                            .build());
            assertEquals(ConversionStatus.CONVERTED, crossDir.status(), "Cross-dir .jpeg -> JPG converts");
            assertEquals(exportDir.resolve("holiday.jpg"), crossDir.outputPath(), "Exported path in outputDirectory");
            assertTrue(Files.exists(crossDir.outputPath()), "Cross-dir output exists");
            BufferedImage exportedImg = RasterCast.read(crossDir.outputPath());
            assertEquals(28, exportedImg.getWidth(), "Exported width");
            assertEquals(28, exportedImg.getHeight(), "Exported height");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testExplicitOutputSameFileDifferentFormat() throws Exception {
        Path tempDir = TestAssert.createTempDir("explicit-same");
        try {
            Path srcPng = tempDir.resolve("logo.png");
            ImageIO.write(TestAssert.createSolidRgbImage(24, 24, Color.MAGENTA), "png", srcPng.toFile());
            byte[] originalBytes = Files.readAllBytes(srcPng);

            ConversionResult result = RasterCast.convert(
                    srcPng,
                    srcPng,
                    ConversionOptions.builder(ImageFormat.JPG).deleteOriginals(true).build());
            assertEquals(ConversionStatus.SKIPPED, result.status(), "Explicit same-file skipped");
            assertFalse(result.originalDeleted(), "Original not deleted");
            assertTrue(result.message().startsWith("Output resolves to source file"),
                    "Accurate skip message for mismatched format same-file: " + result.message());
            assertTrue(Files.exists(srcPng), "Original still exists");
            assertTrue(Arrays.equals(originalBytes, Files.readAllBytes(srcPng)), "Original bytes untouched");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testMissingFileDirectoryAndCorruptIcoFailCleanly() throws Exception {
        Path tempDir = TestAssert.createTempDir("fail-inputs");
        try {
            // Missing file must return FAILED (even when extension matches target format)
            Path missing = tempDir.resolve("does_not_exist.png");
            ConversionResult missingResult = RasterCast.convert(missing, ImageFormat.PNG);
            assertEquals(ConversionStatus.FAILED, missingResult.status(), "Missing file returns FAILED");

            // Directory (even named with a supported extension!) must return FAILED, not SKIPPED
            Path dirNamedPng = tempDir.resolve("folder.png");
            Files.createDirectories(dirNamedPng);
            ConversionResult dirResult = RasterCast.convert(dirNamedPng, ImageFormat.PNG);
            assertEquals(ConversionStatus.FAILED, dirResult.status(), "Directory returns FAILED, not SKIPPED");

            // Corrupt .ico file must throw IOException from read() and return FAILED from convert()
            Path corruptIco = tempDir.resolve("corrupt.ico");
            Files.write(corruptIco, new byte[] {0, 0, 1, 0, 99, 0, 12, 34, 56});
            assertThrows(IOException.class,
                    () -> RasterCast.read(corruptIco),
                    "Corrupt ICO throws IOException on read");
            ConversionResult corruptResult = RasterCast.convert(corruptIco, ImageFormat.PNG);
            assertEquals(ConversionStatus.FAILED, corruptResult.status(), "Corrupt ICO returns FAILED on convert");
            assertTrue(Files.exists(corruptIco), "Corrupt ICO untouched");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testSafeDeletionOnMixedBatch() throws Exception {
        Path tempDir = TestAssert.createTempDir("safe-delete");
        try {
            Path validPng = tempDir.resolve("valid.png");
            ImageIO.write(TestAssert.createSolidRgbImage(24, 24, Color.BLUE), "png", validPng.toFile());

            Path corruptPng = tempDir.resolve("corrupt.png");
            Files.write(corruptPng, "not a real png file".getBytes(StandardCharsets.UTF_8));

            Path alreadyJpg = tempDir.resolve("already.jpg");
            ImageIO.write(TestAssert.createSolidRgbImage(24, 24, Color.RED), "jpg", alreadyJpg.toFile());

            BatchConversionResult batch = RasterCast.convertBatch(
                    List.of(validPng, corruptPng, alreadyJpg),
                    ConversionOptions.builder(ImageFormat.JPG).deleteOriginals(true).build());

            assertEquals(3, batch.totalCount(), "Batch total");
            assertEquals(1, batch.convertedCount(), "One valid converted");
            assertEquals(1, batch.failedCount(), "One corrupt failed");
            assertEquals(1, batch.skippedCount(), "One same-format skipped");
            assertEquals(1, batch.deletedCount(), "Only the valid converted original deleted");

            assertFalse(Files.exists(validPng), "Valid original deleted after verified JPG write");
            assertTrue(Files.exists(tempDir.resolve("valid.jpg")), "Converted JPG exists");
            assertTrue(Files.exists(corruptPng), "Corrupt original MUST NOT be deleted on failure");
            assertTrue(Files.exists(alreadyJpg), "Same-format original MUST NOT be deleted");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testConflictPolicies() throws Exception {
        Path tempDir = TestAssert.createTempDir("conflict");
        try {
            Path srcPng = tempDir.resolve("photo.png");
            ImageIO.write(TestAssert.createSolidRgbImage(40, 40, Color.GREEN), "png", srcPng.toFile());

            Path existingJpg = tempDir.resolve("photo.jpg");
            ImageIO.write(TestAssert.createSolidRgbImage(10, 10, Color.RED), "jpg", existingJpg.toFile());
            byte[] existingBytes = Files.readAllBytes(existingJpg);

            // SKIP
            ConversionResult skipped = RasterCast.convert(
                    srcPng,
                    ConversionOptions.builder(ImageFormat.JPG)
                            .conflictPolicy(ConflictPolicy.SKIP)
                            .build());
            assertEquals(ConversionStatus.SKIPPED, skipped.status(), "Conflict SKIP");
            assertTrue(Arrays.equals(existingBytes, Files.readAllBytes(existingJpg)), "Existing file untouched on SKIP");

            // RENAME_UNIQUE
            ConversionResult renamed = RasterCast.convert(
                    srcPng,
                    ConversionOptions.builder(ImageFormat.JPG)
                            .conflictPolicy(ConflictPolicy.RENAME_UNIQUE)
                            .build());
            assertEquals(ConversionStatus.CONVERTED, renamed.status(), "Conflict RENAME_UNIQUE");
            assertEquals(tempDir.resolve("photo (1).jpg"), renamed.outputPath(), "Unique renamed path");
            assertTrue(Files.exists(renamed.outputPath()), "Renamed output exists");
            assertTrue(Arrays.equals(existingBytes, Files.readAllBytes(existingJpg)), "Existing file untouched on RENAME_UNIQUE");

            // OVERWRITE
            ConversionResult overwritten = RasterCast.convert(
                    srcPng,
                    ConversionOptions.builder(ImageFormat.JPG)
                            .conflictPolicy(ConflictPolicy.OVERWRITE)
                            .build());
            assertEquals(ConversionStatus.CONVERTED, overwritten.status(), "Conflict OVERWRITE");
            assertEquals(existingJpg, overwritten.outputPath(), "Overwrote target path");
            BufferedImage newImg = RasterCast.read(existingJpg);
            assertEquals(40, newImg.getWidth(), "Overwritten file now has source dimensions");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testAliasExtensions() throws Exception {
        Path tempDir = TestAssert.createTempDir("aliases");
        try {
            Path jpegFile = tempDir.resolve("vacation.jpeg");
            ImageIO.write(TestAssert.createSolidRgbImage(20, 20, Color.BLUE), "jpg", jpegFile.toFile());

            ConversionResult jpegToPng = RasterCast.convert(jpegFile, ImageFormat.PNG);
            assertEquals(ConversionStatus.CONVERTED, jpegToPng.status(), ".jpeg -> .png");
            assertEquals(ImageFormat.JPG, jpegToPng.sourceFormat(), "Detected source format JPG for .jpeg");
            assertEquals(tempDir.resolve("vacation.png"), jpegToPng.outputPath(), "Output path for .jpeg -> .png");

            Path tiffFile = tempDir.resolve("scan.tiff");
            ImageIO.write(TestAssert.createSolidRgbImage(20, 20, Color.RED), "tif", tiffFile.toFile());

            ConversionResult tiffToBmp = RasterCast.convert(tiffFile, ImageFormat.BMP);
            assertEquals(ConversionStatus.CONVERTED, tiffToBmp.status(), ".tiff -> .bmp");
            assertEquals(ImageFormat.TIF, tiffToBmp.sourceFormat(), "Detected source format TIF for .tiff");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testRelativeNullParentPathResolution() {
        Path relative = Path.of("photo.png");
        assertTrue(relative.getParent() == null, "Relative single-segment path has null parent");

        Path resolved = RasterCast.resolveOutputPath(relative, ImageFormat.JPG, null);
        assertEquals(Path.of("photo.jpg"), resolved, "Sibling resolved cleanly without null\\ prefix");
        assertFalse(resolved.toString().contains("null"), "Resolved path contains no 'null' text");

        Path withOutDir = RasterCast.resolveOutputPath(relative, ImageFormat.ICO, Path.of("exports"));
        assertEquals(Path.of("exports", "photo.ico"), withOutDir, "Output directory respected");
    }

    private void testCooperativeBatchCancellation() throws Exception {
        Path tempDir = TestAssert.createTempDir("cancel");
        try {
            List<Path> files = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                Path p = tempDir.resolve("img_" + i + ".png");
                ImageIO.write(TestAssert.createSolidRgbImage(16, 16, Color.GRAY), "png", p.toFile());
                files.add(p);
            }

            AtomicBoolean cancelFlag = new AtomicBoolean(false);
            AtomicInteger progressCalls = new AtomicInteger(0);

            BatchConversionResult batch = RasterCast.convertBatch(
                    files,
                    ConversionOptions.builder(ImageFormat.BMP).build(),
                    (completed, total, result) -> {
                        progressCalls.incrementAndGet();
                        if (completed == 1) {
                            cancelFlag.set(true);
                        }
                    },
                    cancelFlag::get);

            assertTrue(batch.cancelled(), "Batch marked cancelled");
            assertEquals(4, progressCalls.get(), "Listener notified for every item");
            assertEquals(1, batch.convertedCount(), "Only first item converted before cancellation");
            assertEquals(3, batch.cancelledCount(), "Remaining 3 items marked cancelled");
            assertTrue(Files.exists(tempDir.resolve("img_0.bmp")), "First output written");
            assertFalse(Files.exists(tempDir.resolve("img_1.bmp")), "Cancelled item did not write output");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }
}
