package com.tigjaw.rastercast;

import static com.tigjaw.rastercast.TestAssert.assertEquals;
import static com.tigjaw.rastercast.TestAssert.assertFalse;
import static com.tigjaw.rastercast.TestAssert.assertNotNull;
import static com.tigjaw.rastercast.TestAssert.assertThrows;
import static com.tigjaw.rastercast.TestAssert.assertTrue;

import com.tigjaw.rastercast.core.ConflictPolicy;
import com.tigjaw.rastercast.core.ConversionStatus;
import com.tigjaw.rastercast.core.IconExportResult;
import com.tigjaw.rastercast.core.IconGroupId;
import com.tigjaw.rastercast.core.IconLibrary;
import com.tigjaw.rastercast.core.IconLibraryEntry;
import com.tigjaw.rastercast.core.IconLibraryReader;
import com.tigjaw.rastercast.core.IconLibraryResult;
import com.tigjaw.rastercast.core.IconMaskShape;
import com.tigjaw.rastercast.core.IconMaskSpec;
import com.tigjaw.rastercast.core.IconSourceSpec;
import com.tigjaw.rastercast.core.RasterCast;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Comprehensive unit and integration tests for PE32/PE32+ {@code .dll} / {@code .icl} icon
 * library reading, resilience, lossless passthrough, PNG export, in-place overwrite, and
 * filename sanitization.
 */
public final class PeResourceReaderTest {

    public void runAll() throws Exception {
        testIconGroupIdAndSanitization();
        testPe32RoundTripDllAndIcl();
        testSyntheticPe32PlusMultiSectionNamedAndMultiLang();
        testMalformedAndCorruptPeResilience();
        testLosslessPassthroughVsMaskedAndCropped();
        testExportIconsAsPngAndSafety();
        testInPlaceOverwriteClosesReadersFirst();
        testRealShell32SmokeRead();
    }

    private void testIconGroupIdAndSanitization() {
        IconGroupId num = IconGroupId.ofInt(101);
        assertTrue(num.isNumeric(), "101 is numeric");
        assertEquals(101, num.intId(), "intId == 101");
        assertEquals(null, num.name(), "name == null for numeric");
        assertEquals("ID 101", num.displayLabel(), "displayLabel");
        assertEquals("id:101", num.canonicalToken(), "canonicalToken");
        assertEquals("id101", num.fileNameToken(), "fileNameToken");

        IconGroupId named = IconGroupId.ofName("MAINICON");
        assertFalse(named.isNumeric(), "MAINICON is named");
        assertEquals("MAINICON", named.name(), "name == MAINICON");
        assertEquals("MAINICON", named.displayLabel(), "displayLabel");
        assertEquals("name:MAINICON", named.canonicalToken(), "canonicalToken");
        assertEquals("MAINICON", named.fileNameToken(), "fileNameToken");
        assertThrows(IllegalStateException.class, named::intId, "intId throws on named");

        assertThrows(IllegalArgumentException.class, () -> IconGroupId.ofInt(0), "id 0 rejected");
        assertThrows(IllegalArgumentException.class, () -> IconGroupId.ofInt(65536), "id 65536 rejected");
        assertThrows(IllegalArgumentException.class, () -> IconGroupId.ofName("   "), "blank name rejected");

        assertEquals("_CON", IconGroupId.sanitizeFileNameToken("CON"), "CON reserved");
        assertEquals("_prn", IconGroupId.sanitizeFileNameToken("prn"), "prn reserved");
        assertEquals("_COM1", IconGroupId.sanitizeFileNameToken("COM1"), "COM1 reserved");
        assertEquals("_LPT9", IconGroupId.sanitizeFileNameToken("LPT9"), "LPT9 reserved");
        assertEquals("icon", IconGroupId.sanitizeFileNameToken("  ...  "), "dots/spaces fallback");
        assertEquals("a_b_c_d", IconGroupId.sanitizeFileNameToken("a<b>c:d.  "), "illegal chars + trailing");
        String longName = "X".repeat(90);
        assertEquals(64, IconGroupId.sanitizeFileNameToken(longName).length(), "truncated to 64");
    }

    private void testPe32RoundTripDllAndIcl() throws Exception {
        Path tempDir = TestAssert.createTempDir("pe32-roundtrip");
        try {
            Path img1 = tempDir.resolve("red.png");
            Path img2 = tempDir.resolve("blue.png");
            ImageIO.write(createSolidAlphaImage(128, new Color(220, 40, 40)), "png", img1.toFile());
            ImageIO.write(createSolidAlphaImage(64, new Color(30, 80, 220)), "png", img2.toFile());

            List<IconSourceSpec> specs = List.of(
                    IconSourceSpec.autoCentered(img1),
                    IconSourceSpec.autoCentered(img2));

            for (String ext : List.of("dll", "icl")) {
                Path libPath = tempDir.resolve("sample." + ext);
                IconLibraryResult buildRes = RasterCast.buildIconLibrary(specs, libPath, null, null);
                assertTrue(buildRes.isSuccess(), "Built " + libPath.getFileName());

                IconLibrary lib = RasterCast.readIconLibrary(libPath);
                assertFalse(lib.isPe64(), ext + " is PE32");
                assertEquals(2, lib.iconCount(), ext + " has 2 icons");
                assertEquals(0, lib.skippedGroupCount(), ext + " has 0 skipped groups");

                IconLibraryEntry e0 = lib.entries().get(0);
                IconLibraryEntry e1 = lib.entries().get(1);
                assertEquals(IconGroupId.ofInt(1), e0.groupId(), "group 1");
                assertEquals(6, e0.frameCount(), "128px has 6 frames (16..128)");
                assertEquals(128, e0.bestWidth(), "bestWidth 128");
                assertEquals(5, e1.frameCount(), "64px has 5 frames (16..64)");
                assertEquals(64, e1.bestWidth(), "bestWidth 64");

                BufferedImage best0 = lib.readBestImage(e0.groupId());
                assertEquals(128, best0.getWidth(), "decoded best0 width");
                int rgb = best0.getRGB(90, 64);
                assertTrue(((rgb >>> 16) & 0xFF) > 190, "red pixel retained");
                assertEquals(0, (best0.getRGB(0, 64) >>> 24) & 0xFF, "transparent left pixel retained");

                List<BufferedImage> all1 = lib.readAllFrames(e1.groupId());
                assertEquals(5, all1.size(), "all 5 frames decoded");

                byte[] icoBytes = lib.toIcoBytes(e0.groupId());
                Path extracted = tempDir.resolve("extracted." + ext + ".ico");
                Files.write(extracted, icoBytes);
                assertEquals(6, RasterCast.readAllImages(extracted).size(), "extracted .ico has 6 frames");
            }
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testSyntheticPe32PlusMultiSectionNamedAndMultiLang() throws Exception {
        Path tempDir = TestAssert.createTempDir("pe32plus-synth");
        try {
            byte[] pngEnUs = encodePng(createSolidColorSquare(32, new Color(10, 200, 30)));
            byte[] pngGerman = encodePng(createSolidColorSquare(32, new Color(220, 20, 20)));
            byte[] pngNeutral = encodePng(createSolidColorSquare(32, new Color(20, 20, 220)));

            // Build synthetic PE32+ DLL with .text @ RVA 0x1000, .rsrc @ RVA 0x5000
            // Group "MAINICON" (multi-lang: 0x0407 German, 0x0409 en-US, 0x0000 Neutral) -> RT_ICON 1
            // Group ID 101 (Neutral only) -> RT_ICON 2
            // Plus a dangling frame in ID 101 pointing to non-existent RT_ICON 999
            byte[] peBytes = buildSyntheticPe32Plus(
                    pngGerman,
                    pngEnUs,
                    pngNeutral,
                    false);

            Path libPath = tempDir.resolve("app64.dll");
            Files.write(libPath, peBytes);

            IconLibrary lib = RasterCast.readIconLibrary(libPath);
            assertTrue(lib.isPe64(), "Detected PE32+ (64-bit)");
            assertEquals(2, lib.iconCount(), "2 unique icon groups (no duplicates across languages)");
            assertEquals(0, lib.skippedGroupCount(), "0 skipped groups");

            IconLibraryEntry mainEntry = lib.entries().get(0);
            assertEquals(IconGroupId.ofName("MAINICON"), mainEntry.groupId(), "named entry comes first");
            assertEquals("app64_MAINICON", mainEntry.suggestedBaseName("app64"), "suggested base name");
            BufferedImage mainImg = lib.readBestImage(mainEntry.groupId());
            // 0x0409 (en-US) is GREEN (10, 200, 30)
            int c = mainImg.getRGB(16, 16);
            assertTrue(((c >>> 8) & 0xFF) > 180, "0x0409 en-US green frame selected over 0x0407 and 0x0000");

            IconLibraryEntry id101 = lib.entries().get(1);
            assertEquals(IconGroupId.ofInt(101), id101.groupId(), "numeric ID 101 second");
            assertEquals(1, id101.frameCount(), "1 valid frame in ID 101");
            assertEquals(1, id101.skippedFrameCount(), "1 dangling RT_ICON frame skipped");
            BufferedImage img101 = lib.readBestImage(id101.groupId());
            int b = img101.getRGB(16, 16);
            assertTrue((b & 0xFF) > 180, "Neutral blue frame decoded for ID 101");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testMalformedAndCorruptPeResilience() throws Exception {
        Path tempDir = TestAssert.createTempDir("pe-malformed");
        try {
            // 1. No MZ
            Path noMz = tempDir.resolve("nomz.dll");
            Files.write(noMz, new byte[128]);
            assertThrows(IOException.class, () -> RasterCast.readIconLibrary(noMz), "No MZ rejected");

            // 2. 16-bit NE signature
            byte[] ne = new byte[128];
            ne[0] = 'M';
            ne[1] = 'Z';
            putU32LE(ne, 0x3C, 0x40);
            ne[0x40] = 'N';
            ne[0x41] = 'E';
            Path neFile = tempDir.resolve("legacy16.icl");
            Files.write(neFile, ne);
            IOException neEx = assertThrows(IOException.class, () -> RasterCast.readIconLibrary(neFile), "16-bit NE rejected");
            assertTrue(neEx.getMessage().contains("16-bit"), "Clear 16-bit NE error message");

            // 3. Truncated file
            Path trunc = tempDir.resolve("trunc.dll");
            Files.write(trunc, new byte[]{'M', 'Z', 0x00});
            assertThrows(IOException.class, () -> RasterCast.readIconLibrary(trunc), "Truncated rejected");

            // 4. Bad e_lfanew
            byte[] badLfanew = new byte[128];
            badLfanew[0] = 'M';
            badLfanew[1] = 'Z';
            putU32LE(badLfanew, 0x3C, 0x5000);
            Path badLf = tempDir.resolve("badlfanew.dll");
            Files.write(badLf, badLfanew);
            assertThrows(IOException.class, () -> RasterCast.readIconLibrary(badLf), "Bad e_lfanew rejected");

            // 5. Bad optional header magic 0x030B
            byte[] badMagic = buildMinimalPeHeader(0x030B, 1, 0x1000, 0x100);
            Path badMagicFile = tempDir.resolve("badmagic.dll");
            Files.write(badMagicFile, badMagic);
            assertThrows(IOException.class, () -> RasterCast.readIconLibrary(badMagicFile), "Bad opt magic rejected");

            // 6. 0 sections & >96 sections
            byte[] zeroSec = buildMinimalPeHeader(0x010B, 0, 0x1000, 0x100);
            Path zeroSecFile = tempDir.resolve("zerosec.dll");
            Files.write(zeroSecFile, zeroSec);
            assertThrows(IOException.class, () -> RasterCast.readIconLibrary(zeroSecFile), "0 sections rejected");

            byte[] tooManySec = buildMinimalPeHeader(0x010B, 97, 0x1000, 0x100);
            Path tooManySecFile = tempDir.resolve("toomany.dll");
            Files.write(tooManySecFile, tooManySec);
            assertThrows(IOException.class, () -> RasterCast.readIconLibrary(tooManySecFile), "97 sections rejected");

            // 7. No resource table (RVA = 0, Size = 0)
            byte[] noRsrc = buildMinimalPeHeader(0x010B, 1, 0, 0);
            Path noRsrcFile = tempDir.resolve("norsrc.dll");
            Files.write(noRsrcFile, noRsrc);
            assertThrows(IOException.class, () -> RasterCast.readIconLibrary(noRsrcFile), "No resource table rejected");

            // 8. Out-of-bounds resource RVA
            byte[] oobRsrc = buildMinimalPeHeader(0x010B, 1, 0x99000, 0x100);
            Path oobRsrcFile = tempDir.resolve("oob.dll");
            Files.write(oobRsrcFile, oobRsrc);
            assertThrows(IOException.class, () -> RasterCast.readIconLibrary(oobRsrcFile), "OOB RVA rejected");

            // 9. Cyclic resource directory loop (Level 2 points back to Level 1 offset 0)
            byte[] cyclic = buildSyntheticPe32Plus(
                    encodePng(createSolidColorSquare(16, Color.RED)),
                    encodePng(createSolidColorSquare(16, Color.GREEN)),
                    encodePng(createSolidColorSquare(16, Color.BLUE)),
                    true);
            Path cyclicFile = tempDir.resolve("cyclic.dll");
            Files.write(cyclicFile, cyclic);
            assertThrows(IOException.class, () -> RasterCast.readIconLibrary(cyclicFile), "Cyclic directory rejected");

            // 10. Windows 11 MUI stub hint on .dll missing RT_GROUP_ICON
            Path sysShell32 = Path.of("C:\\Windows\\System32\\shell32.dll");
            if (Files.isRegularFile(sysShell32)
                    && Files.isRegularFile(Path.of("C:\\Windows\\SystemResources\\shell32.dll.mun"))) {
                IOException muiEx = assertThrows(
                        IOException.class,
                        () -> RasterCast.readIconLibrary(sysShell32),
                        "MUI stub shell32.dll throws IOException");
                assertTrue(muiEx.getMessage().contains("shell32.dll.mun"),
                        "MUI stub hint mentions shell32.dll.mun: " + muiEx.getMessage());
                assertTrue(muiEx.getMessage().contains("MUI stubs"),
                        "MUI stub hint explains MUI stubs: " + muiEx.getMessage());
            }
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testLosslessPassthroughVsMaskedAndCropped() throws Exception {
        Path tempDir = TestAssert.createTempDir("pe-passthrough");
        try {
            Path srcPng = tempDir.resolve("icon.png");
            ImageIO.write(createSolidColorSquare(256, new Color(40, 120, 220)), "png", srcPng.toFile());

            Path origDll = tempDir.resolve("orig.dll");
            IconLibraryResult res1 = RasterCast.buildIconLibrary(
                    List.of(IconSourceSpec.autoCentered(srcPng)), origDll, null, null);
            assertTrue(res1.isSuccess(), "Initial DLL built");

            IconLibrary origLib = RasterCast.readIconLibrary(origDll);
            IconGroupId gid = origLib.entries().get(0).groupId();
            byte[] origIcoBytes = origLib.toIcoBytes(gid);
            List<byte[]> origPayloads = extractIcoFramePayloads(origIcoBytes);
            assertEquals(7, origPayloads.size(), "7 frames in original icon");

            // Untouched library icon -> .ico (lossless)
            Path outIcoDir = tempDir.resolve("ico-out");
            IconSourceSpec untouchedSpec = IconSourceSpec.fromLibrary(origDll, gid);
            IconExportResult icoRes = RasterCast.exportIconsAsIco(
                    List.of(untouchedSpec), outIcoDir, ConflictPolicy.RENAME_UNIQUE, null, null);
            assertEquals(1, icoRes.exportedCount(), "Exported lossless .ico");
            byte[] exportedIcoBytes = Files.readAllBytes(icoRes.results().get(0).outputPath());
            assertTrue(Arrays.equals(origIcoBytes, exportedIcoBytes),
                    "Lossless .ico bytes match raw library frames bit-for-bit");

            // Untouched library icon -> .dll (lossless RT_ICON payloads)
            Path copyDll = tempDir.resolve("copy.dll");
            IconLibraryResult copyRes = RasterCast.buildIconLibrary(List.of(untouchedSpec), copyDll, null, null);
            assertTrue(copyRes.isSuccess(), "Built lossless copy.dll");
            IconLibrary copyLib = RasterCast.readIconLibrary(copyDll);
            List<byte[]> copyPayloads = extractIcoFramePayloads(copyLib.toIcoBytes(IconGroupId.ofInt(1)));
            assertEquals(origPayloads.size(), copyPayloads.size(), "Same frame count in copy.dll");
            for (int i = 0; i < origPayloads.size(); i++) {
                assertTrue(Arrays.equals(origPayloads.get(i), copyPayloads.get(i)),
                        "Frame " + i + " payload preserved bit-exact");
            }

            // Masked (Squircle) library icon -> .ico (re-rendered with transparent corners)
            IconSourceSpec maskedSpec = IconSourceSpec.fromLibrary(
                    origDll, gid, IconMaskSpec.of(IconMaskShape.SQUIRCLE));
            IconExportResult maskedRes = RasterCast.exportIconsAsIco(
                    List.of(maskedSpec), outIcoDir, ConflictPolicy.RENAME_UNIQUE, null, null);
            assertEquals(1, maskedRes.exportedCount(), "Exported masked .ico");
            BufferedImage maskedBest = RasterCast.read(maskedRes.results().get(0).outputPath());
            assertEquals(0, (maskedBest.getRGB(0, 0) >>> 24) & 0xFF, "Squircle top-left corner alpha == 0");
            assertEquals(255, (maskedBest.getRGB(128, 128) >>> 24) & 0xFF, "Squircle center opaque");

            // Cropped library icon -> .dll (re-rendered capped at crop size)
            IconSourceSpec croppedSpec = IconSourceSpec.fromLibrary(
                    origDll, gid, "cropped_icon", new Rectangle(64, 64, 64, 64), IconMaskSpec.none());
            Path croppedDll = tempDir.resolve("cropped.dll");
            IconLibraryResult cropRes = RasterCast.buildIconLibrary(List.of(croppedSpec), croppedDll, null, null);
            assertTrue(cropRes.isSuccess(), "Built cropped.dll");
            IconLibrary cropLib = RasterCast.readIconLibrary(croppedDll);
            assertEquals(64, cropLib.entries().get(0).bestWidth(), "Cropped icon capped at 64px");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testExportIconsAsPngAndSafety() throws Exception {
        Path tempDir = TestAssert.createTempDir("export-png");
        try {
            Path srcPng = tempDir.resolve("avatar.png");
            ImageIO.write(createSolidColorSquare(128, new Color(200, 90, 20)), "png", srcPng.toFile());
            byte[] originalSrcBytes = Files.readAllBytes(srcPng);

            // Build a small library too
            Path libPath = tempDir.resolve("icons.dll");
            assertTrue(RasterCast.buildIconLibrary(
                    List.of(IconSourceSpec.autoCentered(srcPng)), libPath, null, null).isSuccess(),
                    "Built icons.dll");

            // Export library icon with Squircle mask + regular PNG source into same dir as srcPng
            IconSourceSpec libSpec = IconSourceSpec.fromLibrary(
                    libPath,
                    IconGroupId.ofInt(1),
                    "CON", // reserved name must be sanitized to _CON.png
                    null,
                    IconMaskSpec.of(IconMaskShape.SQUIRCLE));
            IconSourceSpec samePngSpec = IconSourceSpec.autoCentered(
                    srcPng, IconMaskSpec.of(IconMaskShape.CIRCLE));

            IconExportResult res = RasterCast.exportIconsAsPng(
                    List.of(libSpec, samePngSpec),
                    tempDir,
                    ConflictPolicy.RENAME_UNIQUE,
                    null,
                    null);
            assertEquals(2, res.exportedCount(), "2 PNGs exported");
            assertEquals(0, res.failedCount(), "0 PNG failures");

            Path sanitizedOut = res.results().get(0).outputPath();
            assertEquals("_CON.png", sanitizedOut.getFileName().toString(), "Reserved name sanitized");
            BufferedImage maskedLibPng = ImageIO.read(sanitizedOut.toFile());
            assertEquals(128, maskedLibPng.getWidth(), "Natural cropped square width");
            assertEquals(0, (maskedLibPng.getRGB(0, 0) >>> 24) & 0xFF, "Squircle alpha preserved");

            Path renamedOut = res.results().get(1).outputPath();
            assertEquals("avatar (1).png", renamedOut.getFileName().toString(), "RENAME_UNIQUE protects source PNG");
            assertTrue(Arrays.equals(originalSrcBytes, Files.readAllBytes(srcPng)), "Original PNG untouched");

            // OVERWRITE protects source PNG by skipping
            IconExportResult overwriteRes = RasterCast.exportIconsAsPng(
                    List.of(samePngSpec), tempDir, ConflictPolicy.OVERWRITE, null, null);
            assertEquals(ConversionStatus.SKIPPED, overwriteRes.results().get(0).status(),
                    "OVERWRITE skips same source PNG");
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testInPlaceOverwriteClosesReadersFirst() throws Exception {
        Path tempDir = TestAssert.createTempDir("inplace-overwrite");
        try {
            Path img1 = tempDir.resolve("i1.png");
            Path img2 = tempDir.resolve("i2.png");
            Path img3 = tempDir.resolve("i3.png");
            ImageIO.write(createSolidColorSquare(64, Color.RED), "png", img1.toFile());
            ImageIO.write(createSolidColorSquare(64, Color.GREEN), "png", img2.toFile());
            ImageIO.write(createSolidColorSquare(64, Color.BLUE), "png", img3.toFile());

            Path editableDll = tempDir.resolve("editable.dll");
            assertTrue(RasterCast.buildIconLibrary(
                    List.of(
                            IconSourceSpec.autoCentered(img1),
                            IconSourceSpec.autoCentered(img2),
                            IconSourceSpec.autoCentered(img3)),
                    editableDll,
                    null,
                    null).isSuccess(),
                    "Built editable.dll with 3 icons");

            // Read library, drop icon #2, overwrite editable.dll directly in place
            IconLibrary lib = RasterCast.readIconLibrary(editableDll);
            assertEquals(3, lib.iconCount(), "3 icons initially");

            List<IconSourceSpec> remaining = List.of(
                    IconSourceSpec.fromLibrary(editableDll, lib.entries().get(0).groupId()),
                    IconSourceSpec.fromLibrary(editableDll, lib.entries().get(2).groupId()));

            IconLibraryResult overwriteRes = RasterCast.buildIconLibrary(remaining, editableDll, null, null);
            assertTrue(overwriteRes.isSuccess(), "In-place overwrite succeeded: " + overwriteRes.message());

            IconLibrary reloaded = RasterCast.readIconLibrary(editableDll);
            assertEquals(2, reloaded.iconCount(), "Reloaded editable.dll has 2 icons");
            // Icon 0 is RED, Icon 1 is now BLUE
            BufferedImage b0 = reloaded.readBestImage(reloaded.entries().get(0).groupId());
            BufferedImage b1 = reloaded.readBestImage(reloaded.entries().get(1).groupId());
            assertTrue(((b0.getRGB(32, 32) >>> 16) & 0xFF) > 200, "First icon still RED");
            assertTrue((b1.getRGB(32, 32) & 0xFF) > 200, "Second icon is now BLUE");

            // Ensure zero leftover .rastercast-* temp files
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(tempDir, ".rastercast-*")) {
                assertFalse(stream.iterator().hasNext(), "No leftover .rastercast-* temp files");
            }
        } finally {
            TestAssert.deleteRecursively(tempDir);
        }
    }

    private void testRealShell32SmokeRead() throws Exception {
        // On Windows 10 (1903+) / 11, shell32.dll is a MUI stub whose icons live in shell32.dll.mun.
        Path munPath = Path.of("C:\\Windows\\SystemResources\\shell32.dll.mun");
        Path dllPath = Path.of("C:\\Windows\\System32\\shell32.dll");
        Path target = Files.isRegularFile(munPath) ? munPath : dllPath;
        if (!Files.isRegularFile(target)) {
            System.out.println("  (skipping shell32 smoke test — file not present)");
            return;
        }
        IconLibrary lib = RasterCast.readIconLibrary(target);
        assertTrue(lib.iconCount() >= 10, target.getFileName() + " has >= 10 icons (found " + lib.iconCount() + ")");
        int count = Math.min(10, lib.iconCount());
        int decoded = 0;
        try (IconLibraryReader reader = lib.openReader()) {
            for (int i = 0; i < count; i++) {
                IconLibraryEntry entry = lib.entries().get(i);
                BufferedImage img = reader.readBestImage(entry.groupId());
                assertNotNull(img, "Decoded " + target.getFileName() + " icon #" + i);
                assertTrue(img.getWidth() > 0 && img.getHeight() > 0, "Positive dimensions");
                decoded++;
            }
        }
        System.out.println("  (" + target.getFileName() + " smoke: pe64=" + lib.isPe64()
                + ", iconCount=" + lib.iconCount()
                + ", skippedGroups=" + lib.skippedGroupCount()
                + ", decodedFirst=" + decoded + ")");
    }

    // --- Test Helpers ---

    private static BufferedImage createSolidAlphaImage(int size, Color color) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(color);
            g.fillRect(size / 2, 0, size - size / 2, size);
        } finally {
            g.dispose();
        }
        return img;
    }

    private static BufferedImage createSolidColorSquare(int size, Color color) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setColor(color);
            g.fillRect(0, 0, size, size);
        } finally {
            g.dispose();
        }
        return img;
    }

    private static byte[] encodePng(BufferedImage img) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return baos.toByteArray();
    }

    private static List<byte[]> extractIcoFramePayloads(byte[] ico) {
        int count = readU16LE(ico, 4);
        List<byte[]> payloads = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int off = 6 + i * 16;
            int len = readS32LE(ico, off + 8);
            int imgOff = readS32LE(ico, off + 12);
            payloads.add(Arrays.copyOfRange(ico, imgOff, imgOff + len));
        }
        return payloads;
    }

    private static byte[] buildMinimalPeHeader(int optMagic, int numSections, int rsrcRva, int rsrcSize) {
        int peOffset = 0x80;
        int optSize = optMagic == 0x020B ? 0xF0 : 0xE0;
        int sectionOff = peOffset + 4 + 20 + optSize;
        byte[] buf = new byte[0x400];
        putU16LE(buf, 0, 0x5A4D);
        putU32LE(buf, 0x3C, peOffset);
        buf[peOffset] = 'P';
        buf[peOffset + 1] = 'E';
        putU16LE(buf, peOffset + 4 + 2, numSections);
        putU16LE(buf, peOffset + 4 + 16, optSize);
        int optOff = peOffset + 24;
        putU16LE(buf, optOff, optMagic);
        int numRvaOff = optOff + (optMagic == 0x020B ? 108 : 92);
        int dataDirOff = optOff + (optMagic == 0x020B ? 112 : 96);
        putU32LE(buf, numRvaOff, 16);
        putU32LE(buf, dataDirOff + 16, rsrcRva);
        putU32LE(buf, dataDirOff + 20, rsrcSize);
        if (numSections >= 1 && numSections <= 96 && sectionOff + 40 <= buf.length) {
            byte[] name = ".rsrc".getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(name, 0, buf, sectionOff, name.length);
            putU32LE(buf, sectionOff + 8, 0x100);
            putU32LE(buf, sectionOff + 12, 0x1000);
            putU32LE(buf, sectionOff + 16, 0x200);
            putU32LE(buf, sectionOff + 20, 0x200);
        }
        return buf;
    }

    private static byte[] buildSyntheticPe32Plus(
            byte[] pngGerman,
            byte[] pngEnUs,
            byte[] pngNeutral,
            boolean cyclicLoop) {
        int textRva = 0x1000;
        int textRawOff = 0x400;
        int textRawSize = 0x200;
        int rsrcRva = 0x5000;
        int rsrcRawOff = 0x600;

        byte[] grpMain = new byte[6 + 14];
        putU16LE(grpMain, 2, 1);
        putU16LE(grpMain, 4, 1);
        grpMain[6] = 32;
        grpMain[7] = 32;
        putU16LE(grpMain, 10, 1);
        putU16LE(grpMain, 12, 32);
        putU32LE(grpMain, 14, pngEnUs.length);
        putU16LE(grpMain, 18, 1); // RT_ICON 1

        // Group 101 has 1 valid frame (RT_ICON 2) + 1 dangling frame (RT_ICON 999)
        byte[] grp101 = new byte[6 + 2 * 14];
        putU16LE(grp101, 2, 1);
        putU16LE(grp101, 4, 2);
        grp101[6] = 32;
        grp101[7] = 32;
        putU16LE(grp101, 10, 1);
        putU16LE(grp101, 12, 32);
        putU32LE(grp101, 14, pngNeutral.length);
        putU16LE(grp101, 18, 2); // RT_ICON 2
        grp101[20] = 48;
        grp101[21] = 48;
        putU16LE(grp101, 24, 1);
        putU16LE(grp101, 26, 32);
        putU32LE(grp101, 28, 1234);
        putU16LE(grp101, 32, 999); // dangling!

        // Build .rsrc layout
        ByteArrayOutputStream rsrcBuf = new ByteArrayOutputStream();
        byte[] rsrc = new byte[0x4000];
        int l1 = 0; // 16 + 2*8 = 32
        int l2Icon = 32; // 16 + 2*8 = 32 (RT_ICON 1, RT_ICON 2)
        int l2Group = 64; // 16 + 2*8 = 32 (named "MAINICON", ID 101)
        int l3Icon1 = 96; // 16 + 3*8 = 40 (0x0407, 0x0409, 0x0000)
        int l3Icon2 = 136; // 16 + 1*8 = 24 (0x0000)
        int l3GroupMain = 160; // 16 + 1*8 = 24 (0x0409)
        int l3Group101 = 184; // 16 + 1*8 = 24 (0x0000)

        int nameOff = 224; // "MAINICON" in IMAGE_RESOURCE_DIR_STRING_U
        byte[] nameUtf16 = "MAINICON".getBytes(StandardCharsets.UTF_16LE);
        putU16LE(rsrc, nameOff, "MAINICON".length());
        System.arraycopy(nameUtf16, 0, rsrc, nameOff + 2, nameUtf16.length);

        int dataEntryBase = 256; // 6 data entries * 16 = 96
        int payloadBase = 400;

        int pGerman = payloadBase;
        System.arraycopy(pngGerman, 0, rsrc, pGerman, pngGerman.length);
        int pEnUs = align4(pGerman + pngGerman.length);
        System.arraycopy(pngEnUs, 0, rsrc, pEnUs, pngEnUs.length);
        int pNeutral = align4(pEnUs + pngEnUs.length);
        System.arraycopy(pngNeutral, 0, rsrc, pNeutral, pngNeutral.length);
        int pGrpMain = align4(pNeutral + pngNeutral.length);
        System.arraycopy(grpMain, 0, rsrc, pGrpMain, grpMain.length);
        int pGrp101 = align4(pGrpMain + grpMain.length);
        System.arraycopy(grp101, 0, rsrc, pGrp101, grp101.length);
        int rsrcUsed = align4(pGrp101 + grp101.length);

        // Data entries
        writeDataEntry(rsrc, dataEntryBase, rsrcRva + pGerman, pngGerman.length);
        writeDataEntry(rsrc, dataEntryBase + 16, rsrcRva + pEnUs, pngEnUs.length);
        writeDataEntry(rsrc, dataEntryBase + 32, rsrcRva + pNeutral, pngNeutral.length);
        writeDataEntry(rsrc, dataEntryBase + 48, rsrcRva + pNeutral, pngNeutral.length);
        writeDataEntry(rsrc, dataEntryBase + 64, rsrcRva + pGrpMain, grpMain.length);
        writeDataEntry(rsrc, dataEntryBase + 80, rsrcRva + pGrp101, grp101.length);

        // Level 1: RT_ICON=3, RT_GROUP_ICON=14
        putU16LE(rsrc, l1 + 14, 2);
        putU32LE(rsrc, l1 + 16, 3);
        putU32LE(rsrc, l1 + 20, 0x80000000 | (cyclicLoop ? 0 : l2Icon));
        putU32LE(rsrc, l1 + 24, 14);
        putU32LE(rsrc, l1 + 28, 0x80000000 | l2Group);

        // Level 2 RT_ICON: ID 1, ID 2
        putU16LE(rsrc, l2Icon + 14, 2);
        putU32LE(rsrc, l2Icon + 16, 1);
        putU32LE(rsrc, l2Icon + 20, 0x80000000 | l3Icon1);
        putU32LE(rsrc, l2Icon + 24, 2);
        putU32LE(rsrc, l2Icon + 28, 0x80000000 | l3Icon2);

        // Level 2 RT_GROUP_ICON: 1 named ("MAINICON"), 1 ID (101)
        putU16LE(rsrc, l2Group + 12, 1);
        putU16LE(rsrc, l2Group + 14, 1);
        putU32LE(rsrc, l2Group + 16, 0x80000000 | nameOff);
        putU32LE(rsrc, l2Group + 20, 0x80000000 | l3GroupMain);
        putU32LE(rsrc, l2Group + 24, 101);
        putU32LE(rsrc, l2Group + 28, 0x80000000 | l3Group101);

        // Level 3 RT_ICON 1: 0x0407 (German red), 0x0409 (en-US green), 0x0000 (Neutral blue)
        putU16LE(rsrc, l3Icon1 + 14, 3);
        putU32LE(rsrc, l3Icon1 + 16, 0x0407);
        putU32LE(rsrc, l3Icon1 + 20, dataEntryBase);
        putU32LE(rsrc, l3Icon1 + 24, 0x0409);
        putU32LE(rsrc, l3Icon1 + 28, dataEntryBase + 16);
        putU32LE(rsrc, l3Icon1 + 32, 0x0000);
        putU32LE(rsrc, l3Icon1 + 36, dataEntryBase + 32);

        // Level 3 RT_ICON 2: 0x0000
        putU16LE(rsrc, l3Icon2 + 14, 1);
        putU32LE(rsrc, l3Icon2 + 16, 0x0000);
        putU32LE(rsrc, l3Icon2 + 20, dataEntryBase + 48);

        // Level 3 RT_GROUP_ICON "MAINICON": 0x0409
        putU16LE(rsrc, l3GroupMain + 14, 1);
        putU32LE(rsrc, l3GroupMain + 16, 0x0409);
        putU32LE(rsrc, l3GroupMain + 20, dataEntryBase + 64);

        // Level 3 RT_GROUP_ICON 101: 0x0000
        putU16LE(rsrc, l3Group101 + 14, 1);
        putU32LE(rsrc, l3Group101 + 16, 0x0000);
        putU32LE(rsrc, l3Group101 + 20, dataEntryBase + 80);

        int rsrcRawSize = alignUp(rsrcUsed, 0x200);
        byte[] pe = new byte[rsrcRawOff + rsrcRawSize];

        // DOS header
        putU16LE(pe, 0, 0x5A4D);
        putU32LE(pe, 0x3C, 0x80);
        pe[0x80] = 'P';
        pe[0x81] = 'E';
        // COFF header
        putU16LE(pe, 0x84, 0x8664); // AMD64
        putU16LE(pe, 0x86, 2);      // 2 sections (.text, .rsrc)
        putU16LE(pe, 0x94, 0xF0);   // PE32+ optional header size = 240
        putU16LE(pe, 0x96, 0x2022); // DLL
        // PE32+ Optional Header (starts at 0x98)
        int opt = 0x98;
        putU16LE(pe, opt, 0x020B);
        putU32LE(pe, opt + 108, 16);        // NumberOfRvaAndSizes
        putU32LE(pe, opt + 112 + 16, rsrcRva);
        putU32LE(pe, opt + 112 + 20, rsrcUsed);

        // Section 1: .text
        int s1 = opt + 0xF0;
        byte[] textName = ".text".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(textName, 0, pe, s1, textName.length);
        putU32LE(pe, s1 + 8, 0x100);
        putU32LE(pe, s1 + 12, textRva);
        putU32LE(pe, s1 + 16, textRawSize);
        putU32LE(pe, s1 + 20, textRawOff);

        // Section 2: .rsrc
        int s2 = s1 + 40;
        byte[] rsrcName = ".rsrc".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(rsrcName, 0, pe, s2, rsrcName.length);
        putU32LE(pe, s2 + 8, rsrcUsed);
        putU32LE(pe, s2 + 12, rsrcRva);
        putU32LE(pe, s2 + 16, rsrcRawSize);
        putU32LE(pe, s2 + 20, rsrcRawOff);

        System.arraycopy(rsrc, 0, pe, rsrcRawOff, rsrcUsed);
        return pe;
    }

    private static void writeDataEntry(byte[] buf, int off, int rva, int size) {
        putU32LE(buf, off, rva);
        putU32LE(buf, off + 4, size);
    }

    private static int align4(int value) {
        return alignUp(value, 4);
    }

    private static int alignUp(int value, int alignment) {
        int rem = value % alignment;
        return rem == 0 ? value : value + (alignment - rem);
    }

    private static void putU16LE(byte[] buf, int off, int v) {
        buf[off] = (byte) (v & 0xFF);
        buf[off + 1] = (byte) ((v >>> 8) & 0xFF);
    }

    private static void putU32LE(byte[] buf, int off, int v) {
        buf[off] = (byte) (v & 0xFF);
        buf[off + 1] = (byte) ((v >>> 8) & 0xFF);
        buf[off + 2] = (byte) ((v >>> 16) & 0xFF);
        buf[off + 3] = (byte) ((v >>> 24) & 0xFF);
    }

    private static int readU16LE(byte[] buf, int off) {
        return (buf[off] & 0xFF) | ((buf[off + 1] & 0xFF) << 8);
    }

    private static int readS32LE(byte[] buf, int off) {
        return (buf[off] & 0xFF)
                | ((buf[off + 1] & 0xFF) << 8)
                | ((buf[off + 2] & 0xFF) << 16)
                | ((buf[off + 3] & 0xFF) << 24);
    }
}
