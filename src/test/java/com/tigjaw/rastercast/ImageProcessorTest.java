package com.tigjaw.rastercast;

import static com.tigjaw.rastercast.TestAssert.assertEquals;
import static com.tigjaw.rastercast.TestAssert.assertFalse;
import static com.tigjaw.rastercast.TestAssert.assertThrows;
import static com.tigjaw.rastercast.TestAssert.assertTrue;

import com.tigjaw.rastercast.core.IconMaskShape;
import com.tigjaw.rastercast.core.IconMaskSpec;
import com.tigjaw.rastercast.core.ImageProcessor;
import com.tigjaw.rastercast.core.ResizeMode;
import com.tigjaw.rastercast.core.ResizeSpec;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Shape;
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
        testResizeSpecAndComputeDimensions();
        testIconMaskSpecAndShapes();
        testRenderMaskedIconAndPadding();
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

    private void testResizeSpecAndComputeDimensions() {
        ResizeSpec none = ResizeSpec.none();
        assertEquals(ResizeMode.NONE, none.mode(), "NONE mode");
        assertFalse(none.isActive(), "NONE is not active");
        assertEquals(none, ResizeSpec.none(), "NONE singleton equality");

        ResizeSpec fit = ResizeSpec.fitWithin(800, 600);
        assertEquals(ResizeMode.FIT_WITHIN, fit.mode(), "FIT_WITHIN mode");
        assertEquals(800, fit.maxWidth(), "maxWidth");
        assertEquals(600, fit.maxHeight(), "maxHeight");
        assertFalse(fit.allowUpscale(), "allowUpscale default false");
        assertTrue(fit.isActive(), "FIT_WITHIN is active");
        assertEquals(fit, ResizeSpec.fitWithin(800, 600, false), "FIT_WITHIN equals");
        assertEquals(fit.hashCode(), ResizeSpec.fitWithin(800, 600, false).hashCode(), "FIT_WITHIN hashCode");

        ResizeSpec pct100 = ResizeSpec.percentage(100, false);
        assertFalse(pct100.isActive(), "100% is not active");
        assertFalse(ResizeSpec.percentage(150, false).isActive(), ">100% without upscale not active");
        assertTrue(ResizeSpec.percentage(150, true).isActive(), ">100% with upscale is active");
        assertTrue(ResizeSpec.percentage(50, false).isActive(), "<100% is active");

        assertThrows(IllegalArgumentException.class, () -> ResizeSpec.fitWithin(0, 100), "maxWidth < 1 rejected");
        assertThrows(IllegalArgumentException.class, () -> ResizeSpec.fitWithin(100, 20000), "maxHeight > max rejected");
        assertThrows(IllegalArgumentException.class, () -> ResizeSpec.percentage(0), "percent < 1 rejected");
        assertThrows(IllegalArgumentException.class, () -> ResizeSpec.percentage(401), "percent > 400 rejected");

        // Dimensions
        assertEquals(new Dimension(400, 200),
                ImageProcessor.computeTargetDimensions(400, 200, ResizeSpec.none()), "NONE preserves size");
        assertEquals(new Dimension(400, 200),
                ImageProcessor.computeTargetDimensions(400, 200, null), "null preserves size");
        assertEquals(new Dimension(800, 400),
                ImageProcessor.computeTargetDimensions(1600, 800, ResizeSpec.fitWithin(800, 600)), "FIT landscape");
        assertEquals(new Dimension(300, 600),
                ImageProcessor.computeTargetDimensions(800, 1600, ResizeSpec.fitWithin(800, 600)), "FIT portrait");
        assertEquals(new Dimension(100, 1),
                ImageProcessor.computeTargetDimensions(1000, 2, ResizeSpec.fitWithin(100, 100)), "min clamp 1px");
        assertEquals(new Dimension(200, 100),
                ImageProcessor.computeTargetDimensions(200, 100, ResizeSpec.fitWithin(800, 600, false)), "no upscale");
        assertEquals(new Dimension(800, 400),
                ImageProcessor.computeTargetDimensions(200, 100, ResizeSpec.fitWithin(800, 600, true)), "upscale enabled");
        assertEquals(new Dimension(150, 75),
                ImageProcessor.computeTargetDimensions(300, 150, ResizeSpec.percentage(50)), "50% downscale");
        assertEquals(new Dimension(300, 150),
                ImageProcessor.computeTargetDimensions(300, 150, ResizeSpec.percentage(100)), "100% unchanged");
        assertEquals(new Dimension(300, 150),
                ImageProcessor.computeTargetDimensions(300, 150, ResizeSpec.percentage(200, false)), "200% explicit no upscale");
        assertEquals(new Dimension(600, 300),
                ImageProcessor.computeTargetDimensions(300, 150, ResizeSpec.percentage(200, true)), "200% explicit upscale");
        assertTrue(ResizeSpec.percentage(150).allowUpscale(), "1-arg percentage(150) defaults allowUpscale=true");
        assertTrue(ResizeSpec.percentage(150).isActive(), "1-arg percentage(150) is active");
        assertEquals(new Dimension(450, 225),
                ImageProcessor.computeTargetDimensions(300, 150, ResizeSpec.percentage(150)), "150% default upscales");
        assertThrows(IllegalArgumentException.class,
                () -> ImageProcessor.computeTargetDimensions(10000, 10000, ResizeSpec.percentage(200, true)),
                "exceeds MAX_DIMENSION rejected");

        // MAX_EDGE
        assertTrue(ResizeSpec.maxEdge(1920).isActive(), "MAX_EDGE is active");
        assertEquals(new Dimension(1920, 1080),
                ImageProcessor.computeTargetDimensions(3840, 2160, ResizeSpec.maxEdge(1920)), "MAX_EDGE landscape");
        assertEquals(new Dimension(1536, 1920),
                ImageProcessor.computeTargetDimensions(2160, 2700, ResizeSpec.maxEdge(1920)), "MAX_EDGE portrait");
        assertEquals(new Dimension(400, 200),
                ImageProcessor.computeTargetDimensions(400, 200, ResizeSpec.maxEdge(1000, false)), "MAX_EDGE no upscale");
        assertEquals(new Dimension(1000, 500),
                ImageProcessor.computeTargetDimensions(400, 200, ResizeSpec.maxEdge(1000, true)), "MAX_EDGE upscale");
        assertEquals(ResizeSpec.maxEdge(1920, false), ResizeSpec.maxEdge(1920), "MAX_EDGE equals");
        assertEquals(ResizeSpec.maxEdge(1920, false).hashCode(), ResizeSpec.maxEdge(1920).hashCode(), "MAX_EDGE hashCode");
        assertThrows(IllegalArgumentException.class, () -> ResizeSpec.maxEdge(0), "maxEdge < 1 rejected");
        assertThrows(IllegalArgumentException.class, () -> ResizeSpec.maxEdge(20000), "maxEdge > max rejected");

        // MAX_WIDTH
        assertTrue(ResizeSpec.maxWidth(800).isActive(), "MAX_WIDTH is active");
        assertEquals(new Dimension(800, 400),
                ImageProcessor.computeTargetDimensions(1600, 800, ResizeSpec.maxWidth(800)), "MAX_WIDTH landscape");
        assertEquals(new Dimension(800, 1600),
                ImageProcessor.computeTargetDimensions(1000, 2000, ResizeSpec.maxWidth(800)), "MAX_WIDTH portrait");
        assertEquals(new Dimension(400, 200),
                ImageProcessor.computeTargetDimensions(400, 200, ResizeSpec.maxWidth(800, false)), "MAX_WIDTH no upscale");
        assertEquals(new Dimension(800, 400),
                ImageProcessor.computeTargetDimensions(400, 200, ResizeSpec.maxWidth(800, true)), "MAX_WIDTH upscale");
        assertThrows(IllegalArgumentException.class,
                () -> ImageProcessor.computeTargetDimensions(100, 10000, ResizeSpec.maxWidth(500, true)),
                "MAX_WIDTH overflow > MAX_DIMENSION rejected");
        assertThrows(IllegalArgumentException.class, () -> ResizeSpec.maxWidth(0), "maxWidth factory < 1 rejected");

        // MAX_HEIGHT
        assertTrue(ResizeSpec.maxHeight(600).isActive(), "MAX_HEIGHT is active");
        assertEquals(new Dimension(1200, 600),
                ImageProcessor.computeTargetDimensions(2400, 1200, ResizeSpec.maxHeight(600)), "MAX_HEIGHT landscape");
        assertEquals(new Dimension(300, 600),
                ImageProcessor.computeTargetDimensions(600, 1200, ResizeSpec.maxHeight(600)), "MAX_HEIGHT portrait");
        assertEquals(new Dimension(400, 200),
                ImageProcessor.computeTargetDimensions(400, 200, ResizeSpec.maxHeight(600, false)), "MAX_HEIGHT no upscale");
        assertEquals(new Dimension(1200, 600),
                ImageProcessor.computeTargetDimensions(400, 200, ResizeSpec.maxHeight(600, true)), "MAX_HEIGHT upscale");
        assertThrows(IllegalArgumentException.class,
                () -> ImageProcessor.computeTargetDimensions(10000, 100, ResizeSpec.maxHeight(500, true)),
                "MAX_HEIGHT overflow > MAX_DIMENSION rejected");
        assertThrows(IllegalArgumentException.class, () -> ResizeSpec.maxHeight(20000), "maxHeight factory > max rejected");

        // Enum descriptions non-blank
        for (ResizeMode m : ResizeMode.values()) {
            assertTrue(m.description() != null && !m.description().isBlank(), "ResizeMode description: " + m);
        }
        for (IconMaskShape s : IconMaskShape.values()) {
            assertTrue(s.description() != null && !s.description().isBlank(), "IconMaskShape description: " + s);
        }

        BufferedImage img = TestAssert.createTestRgbaImage(200, 100, Color.BLUE);
        assertTrue(ImageProcessor.resize(img, ResizeSpec.none()) == img, "NONE returns same instance");
        BufferedImage half = ImageProcessor.resize(img, ResizeSpec.percentage(50));
        assertEquals(100, half.getWidth(), "resize(spec) half width");
        assertEquals(50, half.getHeight(), "resize(spec) half height");
        BufferedImage up = ImageProcessor.resize(img, ResizeSpec.fitWithin(400, 400, true));
        assertEquals(400, up.getWidth(), "resize(spec) upscale width");
        assertEquals(200, up.getHeight(), "resize(spec) upscale height");
    }

    private void testIconMaskSpecAndShapes() {
        IconMaskSpec none = IconMaskSpec.none();
        assertTrue(none.isIdentity(), "NONE is identity");
        assertEquals(IconMaskShape.NONE, none.shape(), "default shape NONE");
        assertEquals(IconMaskSpec.DEFAULT_CORNER_RADIUS_PERCENT, none.cornerRadiusPercent(), "default radius 22");
        assertEquals(0, none.paddingPercent(), "default padding 0");
        assertTrue(IconMaskSpec.of(IconMaskShape.ROUNDED_RECT, 0, 0).isIdentity(), "rounded 0% no pad is identity");
        assertFalse(IconMaskSpec.of(IconMaskShape.ROUNDED_RECT, 0, 5).isIdentity(), "rounded 0% with pad not identity");
        assertFalse(IconMaskSpec.of(IconMaskShape.CIRCLE).isIdentity(), "CIRCLE not identity");

        IconMaskSpec modified = none.withShape(IconMaskShape.ROUNDED_RECT)
                .withCornerRadiusPercent(30)
                .withPaddingPercent(10);
        assertEquals(IconMaskShape.ROUNDED_RECT, modified.shape(), "withShape");
        assertEquals(30, modified.cornerRadiusPercent(), "withCornerRadiusPercent");
        assertEquals(10, modified.paddingPercent(), "withPaddingPercent");
        assertEquals(modified, IconMaskSpec.of(IconMaskShape.ROUNDED_RECT, 30, 10), "IconMaskSpec equals");
        assertEquals(modified.hashCode(), IconMaskSpec.of(IconMaskShape.ROUNDED_RECT, 30, 10).hashCode(), "hashCode");

        assertThrows(IllegalArgumentException.class,
                () -> IconMaskSpec.of(IconMaskShape.ROUNDED_RECT, -1, 0), "negative radius rejected");
        assertThrows(IllegalArgumentException.class,
                () -> IconMaskSpec.of(IconMaskShape.ROUNDED_RECT, 51, 0), "radius > 50 rejected");
        assertThrows(IllegalArgumentException.class,
                () -> IconMaskSpec.of(IconMaskShape.CIRCLE, 22, -1), "negative padding rejected");
        assertThrows(IllegalArgumentException.class,
                () -> IconMaskSpec.of(IconMaskShape.CIRCLE, 22, 26), "padding > 25 rejected");

        // Compare squircle vs circle at ~80% half-diagonal (0.5 + 0.5*0.8 = 0.9 -> wait: cx=50, r=50, 80% of corner diag = 50 + 50*0.8 = 90)
        Shape squircle = ImageProcessor.createMaskShape(0, 0, 100, 100, IconMaskSpec.of(IconMaskShape.SQUIRCLE));
        Shape circle = ImageProcessor.createMaskShape(0, 0, 100, 100, IconMaskSpec.of(IconMaskShape.CIRCLE));
        double diagPt = 50.0 + 50.0 * 0.80; // distance from center = sqrt(40^2 + 40^2) = 56.57 > 50
        assertTrue(squircle.contains(diagPt, diagPt), "Squircle contains 80% half-diagonal");
        assertFalse(circle.contains(diagPt, diagPt), "Circle does not contain 80% half-diagonal");
        assertFalse(squircle.contains(1.0, 1.0), "Squircle excludes far corner");
    }

    private void testRenderMaskedIconAndPadding() {
        BufferedImage solid = TestAssert.createSolidRgbImage(100, 100, new Color(20, 130, 220));

        // Non-square rejected
        BufferedImage nonSquare = TestAssert.createSolidRgbImage(100, 60, Color.RED);
        assertThrows(IllegalArgumentException.class,
                () -> ImageProcessor.applyIconMask(nonSquare, IconMaskSpec.of(IconMaskShape.CIRCLE)),
                "Non-square rejected by applyIconMask");

        // NONE keeps corners opaque
        BufferedImage noneOut = ImageProcessor.applyIconMask(solid, IconMaskSpec.none());
        assertEquals(255, alphaAt(noneOut, 0, 0), "NONE keeps top-left corner opaque");

        // CIRCLE clears all 4 corners and keeps center opaque
        BufferedImage circleOut = ImageProcessor.applyIconMask(solid, IconMaskSpec.of(IconMaskShape.CIRCLE));
        assertEquals(0, alphaAt(circleOut, 0, 0), "CIRCLE clears TL corner");
        assertEquals(0, alphaAt(circleOut, 99, 0), "CIRCLE clears TR corner");
        assertEquals(0, alphaAt(circleOut, 0, 99), "CIRCLE clears BL corner");
        assertEquals(0, alphaAt(circleOut, 99, 99), "CIRCLE clears BR corner");
        assertEquals(255, alphaAt(circleOut, 50, 50), "CIRCLE keeps center opaque");

        // ROUNDED_RECT 22% clears corners and keeps mid-edge; 0% keeps corners
        BufferedImage rounded22 = ImageProcessor.applyIconMask(solid, IconMaskSpec.of(IconMaskShape.ROUNDED_RECT, 22, 0));
        assertEquals(0, alphaAt(rounded22, 0, 0), "ROUNDED 22% clears corner");
        assertEquals(255, alphaAt(rounded22, 50, 2), "ROUNDED 22% keeps mid-edge");
        BufferedImage rounded0 = ImageProcessor.applyIconMask(solid, IconMaskSpec.of(IconMaskShape.ROUNDED_RECT, 0, 0));
        assertEquals(255, alphaAt(rounded0, 0, 0), "ROUNDED 0% keeps corner opaque");

        // SQUIRCLE clears (0,0) and is opaque at 80% half-diagonal where circle is transparent
        BufferedImage squircleOut = ImageProcessor.applyIconMask(solid, IconMaskSpec.of(IconMaskShape.SQUIRCLE));
        assertEquals(0, alphaAt(squircleOut, 0, 0), "SQUIRCLE clears (0,0)");
        assertEquals(255, alphaAt(squircleOut, 90, 90), "SQUIRCLE opaque at 80% half-diagonal");
        assertEquals(0, alphaAt(circleOut, 90, 90), "CIRCLE transparent at 80% half-diagonal");

        // 20% padding inset-scales distinct border/center colors without clipping border
        BufferedImage framed = new BufferedImage(100, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = framed.createGraphics();
        try {
            g.setColor(Color.RED);
            g.fillRect(0, 0, 100, 100);
            g.setColor(Color.GREEN);
            g.fillRect(20, 20, 60, 60);
        } finally {
            g.dispose();
        }
        BufferedImage padded = ImageProcessor.renderMaskedIcon(
                framed, 100, IconMaskSpec.of(IconMaskShape.NONE, 0, 20));
        assertEquals(0, alphaAt(padded, 5, 5), "Padding area is transparent");
        Color innerBorder = new Color(padded.getRGB(22, 50), true);
        assertTrue(innerBorder.getAlpha() == 255 && innerBorder.getRed() > 200 && innerBorder.getGreen() < 60,
                "Red border preserved inside padded area, got " + innerBorder);
        Color centerColor = new Color(padded.getRGB(50, 50), true);
        assertTrue(centerColor.getAlpha() == 255 && centerColor.getGreen() > 200,
                "Green center preserved, got " + centerColor);

        // Pre-existing PNG alpha preserved under mask
        BufferedImage halfAlpha = TestAssert.createTestRgbaImage(80, 80, Color.BLUE);
        BufferedImage maskedHalf = ImageProcessor.applyIconMask(halfAlpha, IconMaskSpec.of(IconMaskShape.ROUNDED_RECT, 20, 0));
        assertEquals(0, alphaAt(maskedHalf, 10, 40), "Pre-existing transparent left pixel remains transparent");
        assertEquals(255, alphaAt(maskedHalf, 60, 40), "Opaque right pixel remains opaque");
    }

    private static int alphaAt(BufferedImage img, int x, int y) {
        return (img.getRGB(x, y) >>> 24) & 0xFF;
    }
}
