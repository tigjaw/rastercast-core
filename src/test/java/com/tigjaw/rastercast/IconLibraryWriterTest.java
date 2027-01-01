package com.tigjaw.rastercast;

import static com.tigjaw.rastercast.TestAssert.assertEquals;
import static com.tigjaw.rastercast.TestAssert.assertFalse;
import static com.tigjaw.rastercast.TestAssert.assertNotNull;
import static com.tigjaw.rastercast.TestAssert.assertTrue;

import com.tigjaw.rastercast.core.ConflictPolicy;
import com.tigjaw.rastercast.core.ConversionStatus;
import com.tigjaw.rastercast.core.IconExportResult;
import com.tigjaw.rastercast.core.IconLibraryResult;
import com.tigjaw.rastercast.core.IconMaskShape;
import com.tigjaw.rastercast.core.IconMaskSpec;
import com.tigjaw.rastercast.core.IconSourceSpec;
import com.tigjaw.rastercast.core.RasterCast;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

/**
 * Integration tests covering multi-size {@code .ico} exports, byte-level Windows PE32
 * {@code .dll} / {@code .icl} icon library structure validation, and atomic failure/cancellation.
 */
public final class IconLibraryWriterTest {

    public void runAll() throws Exception {
        testMultiSizeIcoExportRoundTripAndSafety();
        testOddAndSub16pxDibPaddingAndRoundTrip();
        testBuildIconLibraryPe32StructureAndPayloads();
        testBuildIconLibraryIclExtension();
        testBuildIconLibraryFailureAndCancellationAtomicity();
        testMaskedIcoExportAndLibrary();
    }

    private void testMultiSizeIcoExportRoundTripAndSafety() throws Exception {
        Path tempDir = TestAssert.createTempDir("icon-export");
        try {
            Path widePng = tempDir.resolve("wide.png");
            ImageIO.write(TestAssert.createTestRgbaImage(512, 300, new Color(25, 110, 220)), "png", widePng.toFile());

            Path smallPng = tempDir.resolve("small.png");
            ImageIO.write(TestAssert.createTestRgbaImage(48, 48, new Color(200, 60, 40)), "png", smallPng.toFile());

            Path customPng = tempDir.resolve("custom.png");
            ImageIO.write(TestAssert.createTestRgbaImage(200, 100, new Color(30, 170, 90)), "png", customPng.toFile());

            List<IconSourceSpec> specs = List.of(
                    IconSourceSpec.autoCentered(widePng),
                    IconSourceSpec.autoCentered(smallPng),
                    IconSourceSpec.cropped(customPng, new Rectangle(110, 10, 80, 80)));

            Path outDir = tempDir.resolve("exported");
            IconExportResult res = RasterCast.exportIconsAsIco(
                    specs, outDir, ConflictPolicy.RENAME_UNIQUE, null, null);

            assertFalse(res.cancelled(), "Export not cancelled");
            assertEquals(3, res.exportedCount(), "3 icons exported");
            assertEquals(0, res.failedCount(), "0 failures");

            // wide.ico: 300x300 auto-center -> 7 frames (16..256), including DIB (<256) and PNG (256)
            List<BufferedImage> wideFrames = RasterCast.readAllImages(outDir.resolve("wide.ico"));
            assertEquals(7, wideFrames.size(), "wide.ico frame count");
            assertEquals(16, wideFrames.get(0).getWidth(), "Smallest frame is 16px");
            assertEquals(256, wideFrames.get(6).getWidth(), "Largest frame is 256px (PNG)");
            // Verify alpha preservation on both 32px DIB and 256px PNG frames
            assertEquals(0, (wideFrames.get(2).getRGB(0, 16) >>> 24) & 0xFF, "32px DIB transparent left pixel");
            assertEquals(255, (wideFrames.get(2).getRGB(31, 16) >>> 24) & 0xFF, "32px DIB opaque right pixel");
            assertEquals(0, (wideFrames.get(6).getRGB(0, 128) >>> 24) & 0xFF, "256px PNG transparent left pixel");
            assertEquals(255, (wideFrames.get(6).getRGB(255, 128) >>> 24) & 0xFF, "256px PNG opaque right pixel");

            // small.ico: 48x48 -> 4 frames (16, 24, 32, 48), never upscaled!
            List<BufferedImage> smallFrames = RasterCast.readAllImages(outDir.resolve("small.ico"));
            assertEquals(4, smallFrames.size(), "small.ico frame count");
            assertEquals(48, smallFrames.get(3).getWidth(), "small.ico max frame capped at 48px");

            // custom.ico: 80x80 right-side crop -> 5 frames (16, 24, 32, 48, 64)
            List<BufferedImage> customFrames = RasterCast.readAllImages(outDir.resolve("custom.ico"));
            assertEquals(5, customFrames.size(), "custom.ico frame count");
            assertEquals(64, customFrames.get(4).getWidth(), "custom.ico max frame 64px");

            // Source-file protection when exporting an existing .ico into its own folder
            Path existingIco = outDir.resolve("small.ico");
            byte[] originalIcoBytes = Files.readAllBytes(existingIco);

            IconExportResult renameSame = RasterCast.exportIconsAsIco(
                    List.of(IconSourceSpec.autoCentered(existingIco)),
                    null,
                    ConflictPolicy.RENAME_UNIQUE,
                    null,
                    null);
            assertEquals(1, renameSame.exportedCount(), "RENAME_UNIQUE writes sibling");
            assertEquals(outDir.resolve("small (1).ico"), renameSame.results().get(0).outputPath(),
                    "Renamed sibling path");
            assertTrue(Arrays.equals(originalIcoBytes, Files.readAllBytes(existingIco)),
                    "Original .ico preserved untouched");

            IconExportResult overwriteSame = RasterCast.exportIconsAsIco(
                    List.of(IconSourceSpec.autoCentered(existingIco)),
                    null,
                    ConflictPolicy.OVERWRITE,
                    null,
                    null);
            assertEquals(ConversionStatus.SKIPPED, overwriteSame.results().get(0).status(),
                    "OVERWRITE protects source .ico by skipping");
            assertTrue(Arrays.equals(originalIcoBytes, Files.readAllBytes(existingIco)),
                    "Original .ico untouched under OVERWRITE");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testOddAndSub16pxDibPaddingAndRoundTrip() throws Exception {
        Path tempDir = TestAssert.createTempDir("dib-odd");
        try {
            // 1. Sub-16px odd square (13x13) and 12x12 through exportIconsAsIco + buildIconLibrary
            Path png12 = tempDir.resolve("tiny12.png");
            Path png13 = tempDir.resolve("odd13.png");
            ImageIO.write(TestAssert.createTestRgbaImage(12, 12, new Color(40, 140, 220)), "png", png12.toFile());
            ImageIO.write(TestAssert.createTestRgbaImage(13, 13, new Color(220, 70, 50)), "png", png13.toFile());

            Path icoDir = tempDir.resolve("icos");
            IconExportResult exp = RasterCast.exportIconsAsIco(
                    List.of(IconSourceSpec.autoCentered(png12), IconSourceSpec.autoCentered(png13)),
                    icoDir,
                    ConflictPolicy.RENAME_UNIQUE,
                    null,
                    null);
            assertEquals(2, exp.exportedCount(), "Sub-16px icons exported");

            BufferedImage read12 = RasterCast.read(icoDir.resolve("tiny12.ico"));
            assertEquals(12, read12.getWidth(), "12x12 round-trip width");
            assertEquals(12, read12.getHeight(), "12x12 round-trip height");
            assertEquals(0, (read12.getRGB(0, 6) >>> 24) & 0xFF, "12x12 transparent left pixel");
            assertEquals(255, (read12.getRGB(11, 6) >>> 24) & 0xFF, "12x12 opaque right pixel");

            BufferedImage read13 = RasterCast.read(icoDir.resolve("odd13.ico"));
            assertEquals(13, read13.getWidth(), "13x13 round-trip width");
            assertEquals(13, read13.getHeight(), "13x13 round-trip height");
            assertEquals(0, (read13.getRGB(0, 6) >>> 24) & 0xFF, "13x13 transparent left pixel");
            assertEquals(255, (read13.getRGB(12, 6) >>> 24) & 0xFF, "13x13 opaque right pixel");

            // 2. Odd 17x17 frame written directly via RasterCast.writeIco -> verify exact DWORD-aligned DIB size
            BufferedImage img17 = TestAssert.createTestRgbaImage(17, 17, new Color(60, 180, 90));
            Path ico17 = tempDir.resolve("odd17.ico");
            RasterCast.writeIco(List.of(img17), ico17);

            byte[] raw17 = Files.readAllBytes(ico17);
            int expectedDib17 = 40 + (17 * 17 * 4) + (((17 + 31) / 32) * 4 * 17); // 40 + 1156 + 68 = 1264
            assertEquals(expectedDib17, u32(raw17, 6 + 8), "17x17 ICONDIRENTRY dwBytesInRes matches exact DWORD-padded DIB");
            assertEquals(6 + 16 + expectedDib17, raw17.length, "17x17 total .ico file size exact");

            BufferedImage read17 = RasterCast.read(ico17);
            assertEquals(17, read17.getWidth(), "17x17 round-trip width");
            assertEquals(17, read17.getHeight(), "17x17 round-trip height");
            assertEquals(0, (read17.getRGB(0, 8) >>> 24) & 0xFF, "17x17 transparent left pixel");
            assertEquals(255, (read17.getRGB(16, 8) >>> 24) & 0xFF, "17x17 opaque right pixel");

            // 3. Verify 12x12 and 13x13 inside compiled PE32 .dll have exact DWORD-aligned DIB sizes
            Path dllPath = tempDir.resolve("odd-sub16.dll");
            IconLibraryResult libRes = RasterCast.buildIconLibrary(
                    List.of(IconSourceSpec.autoCentered(png12), IconSourceSpec.autoCentered(png13)),
                    dllPath,
                    null,
                    null);
            assertTrue(libRes.isSuccess(), "Odd/sub-16 DLL build succeeded");
            byte[] pe = Files.readAllBytes(dllPath);
            int rsrcBase = 0x0200;
            int rtIconSubdirRel = u32(pe, rsrcBase + 20) & 0x7FFFFFFF;
            Map<Integer, byte[]> rtIcons = readLevel2Resources(pe, rsrcBase, rtIconSubdirRel);
            int expectedDib12 = 40 + (12 * 12 * 4) + (((12 + 31) / 32) * 4 * 12); // 664
            int expectedDib13 = 40 + (13 * 13 * 4) + (((13 + 31) / 32) * 4 * 13); // 768
            assertEquals(expectedDib12, rtIcons.get(1).length, "12x12 DLL RT_ICON exact DIB size");
            assertEquals(expectedDib13, rtIcons.get(2).length, "13x13 DLL RT_ICON exact DIB size");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testBuildIconLibraryPe32StructureAndPayloads() throws Exception {
        Path tempDir = TestAssert.createTempDir("pe-dll");
        try {
            Path icon1 = tempDir.resolve("icon1.png");
            Path icon2 = tempDir.resolve("icon2.png");
            Path icon3 = tempDir.resolve("icon3.png");
            ImageIO.write(TestAssert.createTestRgbaImage(300, 300, Color.BLUE), "png", icon1.toFile());   // 7 frames (16..256)
            ImageIO.write(TestAssert.createTestRgbaImage(64, 64, Color.GREEN), "png", icon2.toFile());    // 5 frames (16..64)
            ImageIO.write(TestAssert.createTestRgbaImage(16, 16, Color.ORANGE), "png", icon3.toFile());   // 1 frame (16)

            Path dllPath = tempDir.resolve("my-icons.dll");
            IconLibraryResult result = RasterCast.buildIconLibrary(
                    List.of(
                            IconSourceSpec.autoCentered(icon1),
                            IconSourceSpec.autoCentered(icon2),
                            IconSourceSpec.autoCentered(icon3)),
                    dllPath,
                    null,
                    null);

            assertTrue(result.isSuccess(), "DLL build succeeded: " + result.message());
            assertEquals(3, result.iconCount(), "3 icon groups");
            assertEquals(13, result.totalFrameCount(), "7 + 5 + 1 = 13 total RT_ICON frames");
            assertTrue(Files.exists(dllPath), "DLL exists");

            byte[] pe = Files.readAllBytes(dllPath);
            assertEquals(0, pe.length % 0x200, "PE file size aligned to 0x200 FileAlignment");

            // 1. DOS Header
            assertEquals(0x5A4D, u16(pe, 0x00), "DOS MZ signature");
            assertEquals(0x80, u32(pe, 0x3C), "e_lfanew == 0x80");

            // 2. PE Signature & COFF Header
            assertEquals('P', pe[0x80], "PE[0]");
            assertEquals('E', pe[0x81], "PE[1]");
            assertEquals(0, pe[0x82], "PE[2]");
            assertEquals(0, pe[0x83], "PE[3]");
            assertEquals(0x014C, u16(pe, 0x84), "Machine I386");
            assertEquals(1, u16(pe, 0x86), "NumberOfSections == 1");
            assertEquals(0x00E0, u16(pe, 0x94), "SizeOfOptionalHeader == 0xE0");
            assertEquals(0x2102, u16(pe, 0x96), "COFF Characteristics (DLL | EXECUTABLE | 32BIT)");

            // 3. PE32 Optional Header
            assertEquals(0x010B, u16(pe, 0x98), "PE32 Magic 0x010B");
            assertEquals(0x1000, u32(pe, 0xB8), "SectionAlignment == 0x1000");
            assertEquals(0x0200, u32(pe, 0xBC), "FileAlignment == 0x200");
            assertEquals(0x0200, u32(pe, 0xD4), "SizeOfHeaders == 0x200");
            assertEquals(16, u32(pe, 0xF4), "NumberOfRvaAndSizes == 16");
            assertEquals(0x1000, u32(pe, 0x108), "Resource Directory RVA == 0x1000");
            int rsrcVirtualSize = u32(pe, 0x10C);
            assertTrue(rsrcVirtualSize > 0, "Resource Directory Size > 0");

            // 4. .rsrc Section Header
            String sectionName = new String(pe, 0x178, 5, StandardCharsets.US_ASCII);
            assertEquals(".rsrc", sectionName, "Section name is .rsrc");
            assertEquals(rsrcVirtualSize, u32(pe, 0x180), ".rsrc VirtualSize matches DataDir[2].Size");
            assertEquals(0x1000, u32(pe, 0x184), ".rsrc VirtualAddress == 0x1000");
            int rawRsrcSize = u32(pe, 0x188);
            assertEquals(0, rawRsrcSize % 0x200, ".rsrc SizeOfRawData aligned to 0x200");
            assertEquals(0x0200, u32(pe, 0x18C), ".rsrc PointerToRawData == 0x0200");
            assertEquals(0x40000040, u32(pe, 0x19C), ".rsrc Characteristics");
            assertEquals(0x0200 + rawRsrcSize, pe.length, "Total PE length matches header + raw .rsrc");

            // 5. Parse 3-level .rsrc tree
            int rsrcBase = 0x0200;
            assertEquals(0, u16(pe, rsrcBase + 12), "Level 1 named entries == 0");
            assertEquals(2, u16(pe, rsrcBase + 14), "Level 1 ID entries == 2");

            int type0 = u32(pe, rsrcBase + 16);
            int type0Off = u32(pe, rsrcBase + 20);
            int type1 = u32(pe, rsrcBase + 24);
            int type1Off = u32(pe, rsrcBase + 28);
            assertEquals(3, type0, "First resource type is RT_ICON (3)");
            assertEquals(14, type1, "Second resource type is RT_GROUP_ICON (14)");
            assertTrue((type0Off & 0x80000000) != 0, "RT_ICON entry points to subdir");
            assertTrue((type1Off & 0x80000000) != 0, "RT_GROUP_ICON entry points to subdir");

            Map<Integer, byte[]> rtIconPayloads = readLevel2Resources(pe, rsrcBase, type0Off & 0x7FFFFFFF);
            Map<Integer, byte[]> rtGroupPayloads = readLevel2Resources(pe, rsrcBase, type1Off & 0x7FFFFFFF);
            assertEquals(13, rtIconPayloads.size(), "13 RT_ICON payloads extracted from .rsrc");
            assertEquals(3, rtGroupPayloads.size(), "3 RT_GROUP_ICON payloads extracted from .rsrc");

            // 6. Validate every GRPICONDIR + 14-byte GRPICONDIRENTRY and decode every referenced RT_ICON
            int[] expectedCounts = {7, 5, 1};
            for (int g = 1; g <= 3; g++) {
                byte[] grp = rtGroupPayloads.get(g);
                assertNotNull(grp, "Group icon ID " + g + " present");
                assertEquals(0, u16(grp, 0), "GRPICONDIR idReserved");
                assertEquals(1, u16(grp, 2), "GRPICONDIR idType == 1");
                int count = u16(grp, 4);
                assertEquals(expectedCounts[g - 1], count, "Group " + g + " frame count");
                assertEquals(6 + count * 14, grp.length, "Group " + g + " exact byte length");

                for (int e = 0; e < count; e++) {
                    int eo = 6 + e * 14;
                    int bWidth = grp[eo] & 0xFF;
                    int bHeight = grp[eo + 1] & 0xFF;
                    int width = bWidth == 0 ? 256 : bWidth;
                    int height = bHeight == 0 ? 256 : bHeight;
                    int bytesInRes = u32(grp, eo + 8);
                    int nId = u16(grp, eo + 12);

                    byte[] iconPayload = rtIconPayloads.get(nId);
                    assertNotNull(iconPayload, "Referenced RT_ICON nID=" + nId + " exists");
                    assertEquals(bytesInRes, iconPayload.length, "dwBytesInRes matches payload length");

                    if (width == 256) {
                        // Must be valid PNG
                        assertEquals((byte) 0x89, iconPayload[0], "PNG signature byte 0");
                        assertEquals((byte) 'P', iconPayload[1], "PNG signature byte 1");
                        assertEquals((byte) 'N', iconPayload[2], "PNG signature byte 2");
                        assertEquals((byte) 'G', iconPayload[3], "PNG signature byte 3");
                        BufferedImage decodedPng = ImageIO.read(new ByteArrayInputStream(iconPayload));
                        assertNotNull(decodedPng, "256px PNG resource decodes cleanly");
                        assertEquals(256, decodedPng.getWidth(), "Decoded PNG width");
                        assertEquals(256, decodedPng.getHeight(), "Decoded PNG height");
                    } else {
                        // Must be valid 32-bit BGRA ICO DIB (BITMAPINFOHEADER with biHeight = 2*h)
                        assertEquals(40, u32(iconPayload, 0), "DIB biSize == 40");
                        assertEquals(width, u32(iconPayload, 4), "DIB biWidth");
                        assertEquals(height * 2, u32(iconPayload, 8), "DIB biHeight == 2*height");
                        assertEquals(1, u16(iconPayload, 12), "DIB biPlanes == 1");
                        assertEquals(32, u16(iconPayload, 14), "DIB biBitCount == 32");
                        assertEquals(0, u32(iconPayload, 16), "DIB biCompression == BI_RGB");
                    }
                }
            }
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testBuildIconLibraryIclExtension() throws Exception {
        Path tempDir = TestAssert.createTempDir("pe-icl");
        try {
            Path png = tempDir.resolve("app.png");
            ImageIO.write(TestAssert.createTestRgbaImage(64, 64, Color.MAGENTA), "png", png.toFile());

            Path iclPath = tempDir.resolve("custom.icl");
            IconLibraryResult res = RasterCast.buildIconLibrary(
                    List.of(IconSourceSpec.autoCentered(png)), iclPath, null, null);

            assertTrue(res.isSuccess(), "ICL build succeeded");
            assertTrue(Files.exists(iclPath), "ICL file exists");
            byte[] bytes = Files.readAllBytes(iclPath);
            assertEquals(0x5A4D, u16(bytes, 0x00), "ICL has valid PE/MZ header");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testBuildIconLibraryFailureAndCancellationAtomicity() throws Exception {
        Path tempDir = TestAssert.createTempDir("pe-atomic");
        try {
            Path validPng = tempDir.resolve("good.png");
            ImageIO.write(TestAssert.createSolidRgbImage(32, 32, Color.CYAN), "png", validPng.toFile());

            Path corruptPng = tempDir.resolve("broken.png");
            Files.write(corruptPng, "not a png".getBytes(StandardCharsets.UTF_8));

            // Failure must NOT write any .dll or leave temp files
            Path failedDll = tempDir.resolve("should-not-exist-fail.dll");
            IconLibraryResult failRes = RasterCast.buildIconLibrary(
                    List.of(IconSourceSpec.autoCentered(validPng), IconSourceSpec.autoCentered(corruptPng)),
                    failedDll,
                    null,
                    null);
            assertFalse(failRes.isSuccess(), "Failed build returns isSuccess=false");
            assertFalse(failRes.isCancelled(), "Failed build is not cancelled");
            assertFalse(Files.exists(failedDll), "No partial .dll written on failure");

            // Cancellation after first icon must NOT write any .dll or leave temp files
            Path validPng2 = tempDir.resolve("good2.png");
            ImageIO.write(TestAssert.createSolidRgbImage(32, 32, Color.YELLOW), "png", validPng2.toFile());
            Path cancelDll = tempDir.resolve("should-not-exist-cancel.dll");
            AtomicBoolean cancelFlag = new AtomicBoolean(false);
            AtomicInteger progressCount = new AtomicInteger(0);

            IconLibraryResult cancelRes = RasterCast.buildIconLibrary(
                    List.of(IconSourceSpec.autoCentered(validPng), IconSourceSpec.autoCentered(validPng2)),
                    cancelDll,
                    (completed, total, itemRes) -> {
                        progressCount.incrementAndGet();
                        if (completed == 1) {
                            cancelFlag.set(true);
                        }
                    },
                    cancelFlag::get);
            assertTrue(cancelRes.isCancelled(), "Cancelled build returns isCancelled=true");
            assertFalse(cancelRes.isSuccess(), "Cancelled build is not success");
            assertEquals(2, progressCount.get(), "Listener notified for every item");
            assertFalse(Files.exists(cancelDll), "No .dll written on cancellation");

            // Verify zero leftover .rastercast-* temp files
            try (var stream = Files.list(tempDir)) {
                long tempCount = stream
                        .filter(p -> p.getFileName().toString().startsWith(".rastercast-"))
                        .count();
                assertEquals(0L, tempCount, "Zero leftover temp files");
            }
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testMaskedIcoExportAndLibrary() throws Exception {
        Path tempDir = TestAssert.createTempDir("masked-ico-dll");
        try {
            Path solidPng = tempDir.resolve("badge.png");
            ImageIO.write(TestAssert.createSolidRgbImage(300, 300, new Color(45, 135, 225)), "png", solidPng.toFile());

            IconMaskSpec squirclePad = IconMaskSpec.of(IconMaskShape.SQUIRCLE, 22, 10);
            IconMaskSpec circle = IconMaskSpec.of(IconMaskShape.CIRCLE);

            Path outDir = tempDir.resolve("out");
            IconExportResult exp = RasterCast.exportIconsAsIco(
                    List.of(
                            IconSourceSpec.autoCentered(solidPng, squirclePad),
                            IconSourceSpec.cropped(solidPng, new Rectangle(0, 0, 256, 256), circle)),
                    outDir,
                    ConflictPolicy.RENAME_UNIQUE,
                    null,
                    null);
            assertEquals(2, exp.exportedCount(), "2 masked icons exported");

            List<BufferedImage> squircleFrames = RasterCast.readAllImages(outDir.resolve("badge.ico"));
            BufferedImage sq32 = squircleFrames.get(2); // 32px DIB
            BufferedImage sq256 = squircleFrames.get(6); // 256px PNG
            assertEquals(32, sq32.getWidth(), "sq32 width");
            assertEquals(256, sq256.getWidth(), "sq256 width");
            assertEquals(0, (sq32.getRGB(0, 0) >>> 24) & 0xFF, "sq32 corner transparent");
            assertEquals(255, (sq32.getRGB(16, 16) >>> 24) & 0xFF, "sq32 center opaque");
            assertEquals(0, (sq256.getRGB(0, 0) >>> 24) & 0xFF, "sq256 corner transparent");
            assertEquals(0, (sq256.getRGB(10, 128) >>> 24) & 0xFF, "sq256 10% padding transparent");
            assertEquals(255, (sq256.getRGB(128, 128) >>> 24) & 0xFF, "sq256 center opaque");

            List<BufferedImage> circleFrames = RasterCast.readAllImages(outDir.resolve("badge (1).ico"));
            BufferedImage c32 = circleFrames.get(2);
            BufferedImage c256 = circleFrames.get(6);
            assertEquals(0, (c32.getRGB(0, 0) >>> 24) & 0xFF, "c32 corner transparent");
            assertEquals(255, (c32.getRGB(16, 16) >>> 24) & 0xFF, "c32 center opaque");
            assertEquals(0, (c256.getRGB(0, 0) >>> 24) & 0xFF, "c256 corner transparent");
            assertEquals(255, (c256.getRGB(128, 128) >>> 24) & 0xFF, "c256 center opaque");

            // End-to-end masked PE32 .dll library
            Path dllPath = tempDir.resolve("masked.dll");
            IconLibraryResult libRes = RasterCast.buildIconLibrary(
                    List.of(IconSourceSpec.autoCentered(solidPng, squirclePad)),
                    dllPath,
                    null,
                    null);
            assertTrue(libRes.isSuccess(), "Masked DLL build succeeded");
            byte[] pe = Files.readAllBytes(dllPath);
            int rsrcBase = 0x0200;
            int rtIconSubdirRel = u32(pe, rsrcBase + 20) & 0x7FFFFFFF;
            Map<Integer, byte[]> rtIcons = readLevel2Resources(pe, rsrcBase, rtIconSubdirRel);
            byte[] png256 = rtIcons.get(7);
            BufferedImage decoded256 = ImageIO.read(new ByteArrayInputStream(png256));
            assertEquals(0, (decoded256.getRGB(0, 0) >>> 24) & 0xFF, "DLL 256px corner transparent");
            assertEquals(255, (decoded256.getRGB(128, 128) >>> 24) & 0xFF, "DLL 256px center opaque");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private static Map<Integer, byte[]> readLevel2Resources(byte[] pe, int rsrcBase, int level2Rel) {
        int l2 = rsrcBase + level2Rel;
        int count = u16(pe, l2 + 14);
        Map<Integer, byte[]> map = new HashMap<>();
        int prevId = 0;
        for (int i = 0; i < count; i++) {
            int entryOff = l2 + 16 + i * 8;
            int id = u32(pe, entryOff);
            assertTrue(id > prevId, "Level 2 IDs strictly ascending: " + id + " > " + prevId);
            prevId = id;

            int l3Field = u32(pe, entryOff + 4);
            assertTrue((l3Field & 0x80000000) != 0, "Level 2 points to Level 3 dir");
            int l3 = rsrcBase + (l3Field & 0x7FFFFFFF);
            assertEquals(1, u16(pe, l3 + 14), "Level 3 has 1 language entry");
            assertEquals(0x0409, u32(pe, l3 + 16), "Language ID is 0x0409");

            int dataEntryRel = u32(pe, l3 + 20);
            assertTrue((dataEntryRel & 0x80000000) == 0, "Level 3 points to leaf data entry");
            int dataEntry = rsrcBase + dataEntryRel;

            int rva = u32(pe, dataEntry);
            int size = u32(pe, dataEntry + 4);
            assertTrue(rva >= 0x1000, "Data entry RVA >= 0x1000");
            int rawOffset = rsrcBase + (rva - 0x1000);
            assertTrue(rawOffset + size <= pe.length, "Payload fits within PE file");
            map.put(id, Arrays.copyOfRange(pe, rawOffset, rawOffset + size));
        }
        return map;
    }

    private static int u16(byte[] buf, int offset) {
        return (buf[offset] & 0xFF) | ((buf[offset + 1] & 0xFF) << 8);
    }

    private static int u32(byte[] buf, int offset) {
        return (buf[offset] & 0xFF)
                | ((buf[offset + 1] & 0xFF) << 8)
                | ((buf[offset + 2] & 0xFF) << 16)
                | ((buf[offset + 3] & 0xFF) << 24);
    }
}
