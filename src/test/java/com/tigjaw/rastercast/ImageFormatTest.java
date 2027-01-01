package com.tigjaw.rastercast;

import static com.tigjaw.rastercast.TestAssert.assertEquals;
import static com.tigjaw.rastercast.TestAssert.assertFalse;
import static com.tigjaw.rastercast.TestAssert.assertNull;
import static com.tigjaw.rastercast.TestAssert.assertTrue;

import com.tigjaw.rastercast.core.ImageFormat;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * Unit tests for {@link ImageFormat}.
 */
public final class ImageFormatTest {

    public void runAll() {
        testMetadataAndExtensions();
        testExtensionResolution();
        testSafePathParsing();
        testExtractBaseName();
    }

    private void testMetadataAndExtensions() {
        assertEquals(6, ImageFormat.values().length, "Expected 6 supported formats");
        assertEquals("png", ImageFormat.PNG.primaryExtension(), "PNG primary ext");
        assertEquals("jpg", ImageFormat.JPG.primaryExtension(), "JPG primary ext");
        assertEquals("tif", ImageFormat.TIF.primaryExtension(), "TIF primary ext");
        assertEquals("ico", ImageFormat.ICO.primaryExtension(), "ICO primary ext");

        assertTrue(ImageFormat.PNG.supportsAlpha(), "PNG supports alpha");
        assertTrue(ImageFormat.GIF.supportsAlpha(), "GIF supports alpha");
        assertTrue(ImageFormat.TIF.supportsAlpha(), "TIF supports alpha");
        assertTrue(ImageFormat.ICO.supportsAlpha(), "ICO supports alpha");
        assertFalse(ImageFormat.JPG.supportsAlpha(), "JPG does not support alpha");
        assertFalse(ImageFormat.BMP.supportsAlpha(), "BMP does not support alpha");

        assertTrue(ImageFormat.JPG.supportsCompressionQuality(), "JPG supports compression quality");
        assertFalse(ImageFormat.PNG.supportsCompressionQuality(), "PNG does not support compression quality");
        assertFalse(ImageFormat.GIF.supportsCompressionQuality(), "GIF does not support compression quality");
        assertFalse(ImageFormat.TIF.supportsCompressionQuality(), "TIF does not support compression quality");
        assertFalse(ImageFormat.BMP.supportsCompressionQuality(), "BMP does not support compression quality");
        assertFalse(ImageFormat.ICO.supportsCompressionQuality(), "ICO does not support compression quality");

        assertNull(ImageFormat.ICO.imageIoName(), "ICO is not handled by ImageIO");
        assertEquals("png", ImageFormat.PNG.imageIoName(), "PNG ImageIO name");

        assertEquals(List.of("jpg", "jpeg"), ImageFormat.JPG.extensions(), "JPG alias extensions");
        assertEquals(List.of("tif", "tiff"), ImageFormat.TIF.extensions(), "TIF alias extensions");
        assertTrue(ImageFormat.allExtensions().contains("jpeg"), "allExtensions includes jpeg");
        assertTrue(ImageFormat.allExtensions().contains("tiff"), "allExtensions includes tiff");
        assertEquals(8, ImageFormat.allExtensions().size(), "Expected 8 total extensions");
    }

    private void testExtensionResolution() {
        assertEquals(Optional.of(ImageFormat.JPG), ImageFormat.fromExtension("jpg"), "lowercase jpg");
        assertEquals(Optional.of(ImageFormat.JPG), ImageFormat.fromExtension("JPEG"), "uppercase JPEG");
        assertEquals(Optional.of(ImageFormat.TIF), ImageFormat.fromExtension("Tiff"), "mixed-case Tiff");
        assertEquals(Optional.of(ImageFormat.ICO), ImageFormat.fromExtension("ico"), "ico");
        assertEquals(Optional.empty(), ImageFormat.fromExtension("webp"), "unknown ext");
        assertEquals(Optional.empty(), ImageFormat.fromExtension(""), "empty ext");
        assertEquals(Optional.empty(), ImageFormat.fromExtension("   "), "blank ext");
        assertEquals(Optional.empty(), ImageFormat.fromExtension(null), "null ext");

        assertTrue(ImageFormat.JPG.matchesExtension("jpeg"), "JPG matches jpeg");
        assertTrue(ImageFormat.JPG.matchesExtension("JPG"), "JPG matches JPG");
        assertFalse(ImageFormat.JPG.matchesExtension(".jpg"), "leading dot is not a bare extension");
        assertFalse(ImageFormat.PNG.matchesExtension(null), "null extension does not match");
    }

    private void testSafePathParsing() {
        assertEquals(Optional.of(ImageFormat.PNG),
                ImageFormat.fromPath(Path.of("my.vacation.photo.png")), "multi-dot png");
        assertEquals(Optional.of(ImageFormat.JPG),
                ImageFormat.fromPath(Path.of("dir", "archive.2026.JPEG")), "multi-dot JPEG");
        assertEquals(Optional.of(ImageFormat.TIF),
                ImageFormat.fromPath(Path.of("scan.TIFF")), "uppercase TIFF");
        assertTrue(ImageFormat.isSupported(Path.of("icon.ico")), "ico supported");

        // Edge cases that must be rejected
        assertEquals(Optional.empty(), ImageFormat.fromPath(Path.of("png")), "extensionless file named png");
        assertEquals(Optional.empty(), ImageFormat.fromPath(Path.of(".png")), "dotfile .png");
        assertEquals(Optional.empty(), ImageFormat.fromPath(Path.of("photo.")), "trailing dot");
        assertEquals(Optional.empty(), ImageFormat.fromPath(Path.of("notes.txt")), "unsupported txt");
        assertEquals(Optional.empty(), ImageFormat.fromPath(null), "null path");
        assertFalse(ImageFormat.isSupported(Path.of(".jpg")), "dotfile .jpg unsupported");
    }

    private void testExtractBaseName() {
        assertEquals("my.vacation.photo",
                ImageFormat.extractBaseName(Path.of("my.vacation.photo.png")), "multi-dot base name");
        assertEquals("photo",
                ImageFormat.extractBaseName(Path.of("folder", "photo.jpeg")), "standard base name");
        assertEquals("readme",
                ImageFormat.extractBaseName(Path.of("readme")), "extensionless base name");
        assertEquals(".png",
                ImageFormat.extractBaseName(Path.of(".png")), "dotfile preserved");
        assertEquals("photo",
                ImageFormat.extractBaseName(Path.of("photo.")), "trailing dot stripped");
    }
}
