package com.tigjaw.rastercast;

import static com.tigjaw.rastercast.TestAssert.assertEquals;
import static com.tigjaw.rastercast.TestAssert.assertThrows;
import static com.tigjaw.rastercast.TestAssert.assertTrue;

import com.tigjaw.rastercast.core.ImageProcessor;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;

/**
 * Unit tests for {@link ImageProcessor}.
 */
public final class ImageProcessorTest {

    public void runAll() {
        testFlattenToRgb();
        testToArgb();
        testScaleToFit();
        testResizeProgressive();
        testCropSquareAndCenterSquare();
    }

    private void testFlattenToRgb() {
        BufferedImage rgba = TestAssert.createTestRgbaImage(20, 10, new Color(10, 80, 200, 255));
        BufferedImage flattened = ImageProcessor.flattenToRgb(rgba, Color.WHITE);

        assertEquals(BufferedImage.TYPE_INT_RGB, flattened.getType(), "Flattened image must be TYPE_INT_RGB");
        assertEquals(20, flattened.getWidth(), "Flattened width");
        assertEquals(10, flattened.getHeight(), "Flattened height");

        // Transparent pixel on left should become white background
        assertEquals(Color.WHITE.getRGB(), flattened.getRGB(2, 5), "Transparent pixel flattened to white");
        // Opaque pixel on right should preserve its color
        assertEquals(new Color(10, 80, 200).getRGB(), flattened.getRGB(15, 5), "Opaque pixel preserved");

        // Custom background color
        BufferedImage magentaBg = ImageProcessor.flattenToRgb(rgba, Color.MAGENTA);
        assertEquals(Color.MAGENTA.getRGB(), magentaBg.getRGB(2, 5), "Transparent pixel flattened to magenta");
    }

    private void testToArgb() {
        BufferedImage rgb = TestAssert.createSolidRgbImage(16, 16, Color.GREEN);
        BufferedImage argb = ImageProcessor.toArgb(rgb);
        assertEquals(BufferedImage.TYPE_INT_ARGB, argb.getType(), "Converted to TYPE_INT_ARGB");
        assertEquals(Color.GREEN.getRGB(), argb.getRGB(8, 8), "Pixel color preserved");
        assertTrue(ImageProcessor.toArgb(argb) == argb, "Already ARGB returns same instance");
    }

    private void testScaleToFit() {
        BufferedImage small = TestAssert.createTestRgbaImage(128, 64, Color.BLUE);
        BufferedImage unchanged = ImageProcessor.scaleToFit(small, 256, 256);
        assertTrue(unchanged == small, "Already-fitting image returned unchanged");

        BufferedImage wide = TestAssert.createTestRgbaImage(1000, 500, Color.RED);
        BufferedImage scaledWide = ImageProcessor.scaleToFit(wide, 256, 256);
        assertEquals(256, scaledWide.getWidth(), "Wide image scaled width");
        assertEquals(128, scaledWide.getHeight(), "Wide image proportional height");

        BufferedImage tall = TestAssert.createTestRgbaImage(400, 800, Color.ORANGE);
        BufferedImage scaledTall = ImageProcessor.scaleToFit(tall, 256, 256);
        assertEquals(128, scaledTall.getWidth(), "Tall image proportional width");
        assertEquals(256, scaledTall.getHeight(), "Tall image scaled height");

        assertThrows(IllegalArgumentException.class,
                () -> ImageProcessor.scaleToFit(small, 0, 100),
                "Zero maxWidth rejected");
    }

    private void testResizeProgressive() {
        BufferedImage large = TestAssert.createTestRgbaImage(1024, 1024, Color.CYAN);
        BufferedImage resized = ImageProcessor.resize(large, 64, 64);
        assertEquals(64, resized.getWidth(), "Resized width");
        assertEquals(64, resized.getHeight(), "Resized height");
        assertEquals(BufferedImage.TYPE_INT_ARGB, resized.getType(), "Resized type ARGB");
    }

    private void testCropSquareAndCenterSquare() {
        BufferedImage landscape = TestAssert.createTestRgbaImage(120, 80, Color.BLUE);
        BufferedImage centerLandscape = ImageProcessor.cropCenterSquare(landscape);
        assertEquals(80, centerLandscape.getWidth(), "Landscape center square width");
        assertEquals(80, centerLandscape.getHeight(), "Landscape center square height");

        BufferedImage portrait = TestAssert.createTestRgbaImage(60, 100, Color.BLUE);
        BufferedImage centerPortrait = ImageProcessor.cropCenterSquare(portrait);
        assertEquals(60, centerPortrait.getWidth(), "Portrait center square width");
        assertEquals(60, centerPortrait.getHeight(), "Portrait center square height");

        BufferedImage explicitCrop = ImageProcessor.cropSquare(landscape, new Rectangle(70, 10, 40, 40));
        assertEquals(40, explicitCrop.getWidth(), "Explicit crop width");
        assertEquals(Color.BLUE.getRGB(), explicitCrop.getRGB(20, 20), "Explicit crop pixel from right half");

        assertThrows(IllegalArgumentException.class,
                () -> ImageProcessor.cropSquare(landscape, new Rectangle(0, 0, 50, 40)),
                "Non-square crop rejected");
        assertThrows(IllegalArgumentException.class,
                () -> ImageProcessor.cropSquare(landscape, new Rectangle(100, 0, 40, 40)),
                "Out-of-bounds crop rejected");
    }
}
