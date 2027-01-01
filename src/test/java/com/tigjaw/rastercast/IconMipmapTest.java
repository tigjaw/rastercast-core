package com.tigjaw.rastercast;

import static com.tigjaw.rastercast.TestAssert.assertEquals;
import static com.tigjaw.rastercast.TestAssert.assertFalse;
import static com.tigjaw.rastercast.TestAssert.assertThrows;
import static com.tigjaw.rastercast.TestAssert.assertTrue;

import com.tigjaw.rastercast.core.IconMaskShape;
import com.tigjaw.rastercast.core.IconMaskSpec;
import com.tigjaw.rastercast.core.IconMipmapGenerator;
import com.tigjaw.rastercast.core.IconSourceSpec;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;

/**
 * Unit tests for {@link IconMipmapGenerator} and {@link IconSourceSpec}.
 */
public final class IconMipmapTest {

    public void runAll() {
        testTargetSizesNeverUpscale();
        testGenerateMipmapsPreservesAlpha();
        testGenerateMipmapsWithMask();
        testCropForIconAndSpecValidation();
    }

    private void testTargetSizesNeverUpscale() {
        assertEquals(List.of(16, 24, 32, 48, 64, 128, 256),
                IconMipmapGenerator.targetSizesFor(512), "512px uses full standard ladder");
        assertEquals(List.of(16, 24, 32, 48, 64, 128, 256),
                IconMipmapGenerator.targetSizesFor(256), "256px uses full standard ladder");
        assertEquals(List.of(16, 24, 32, 48, 64, 128),
                IconMipmapGenerator.targetSizesFor(128), "128px caps at 128");
        assertEquals(List.of(16, 24, 32, 48, 64),
                IconMipmapGenerator.targetSizesFor(64), "64px caps at 64");
        assertEquals(List.of(16, 24, 32),
                IconMipmapGenerator.targetSizesFor(40), "40px caps at 32 (never upscales to 48)");
        assertEquals(List.of(16),
                IconMipmapGenerator.targetSizesFor(16), "16px yields [16]");
        assertEquals(List.of(12),
                IconMipmapGenerator.targetSizesFor(12), "12px native pass-through");
        assertEquals(List.of(1),
                IconMipmapGenerator.targetSizesFor(1), "1px native pass-through");

        assertThrows(IllegalArgumentException.class,
                () -> IconMipmapGenerator.targetSizesFor(0), "0px rejected");
        assertThrows(IllegalArgumentException.class,
                () -> IconMipmapGenerator.targetSizesFor(-16), "negative rejected");
    }

    private void testGenerateMipmapsPreservesAlpha() {
        BufferedImage src = TestAssert.createTestRgbaImage(300, 300, new Color(40, 120, 230, 255));
        List<BufferedImage> mipmaps = IconMipmapGenerator.generateMipmaps(src);

        assertEquals(7, mipmaps.size(), "300px square produces 7 mipmaps");
        int[] expectedSizes = {16, 24, 32, 48, 64, 128, 256};
        for (int i = 0; i < expectedSizes.length; i++) {
            BufferedImage frame = mipmaps.get(i);
            int s = expectedSizes[i];
            assertEquals(s, frame.getWidth(), "Frame width at index " + i);
            assertEquals(s, frame.getHeight(), "Frame height at index " + i);
            assertEquals(BufferedImage.TYPE_INT_ARGB, frame.getType(), "Frame type ARGB");

            // Leftmost pixel must remain fully transparent (alpha == 0)
            int leftAlpha = (frame.getRGB(0, s / 2) >>> 24) & 0xFF;
            assertEquals(0, leftAlpha, "Transparent left pixel preserved at " + s + "px");

            // Rightmost pixel must remain fully opaque (alpha == 255)
            int rightAlpha = (frame.getRGB(s - 1, s / 2) >>> 24) & 0xFF;
            assertEquals(255, rightAlpha, "Opaque right pixel preserved at " + s + "px");
        }

        // Non-square image must be rejected
        BufferedImage nonSquare = TestAssert.createTestRgbaImage(100, 60, Color.RED);
        assertThrows(IllegalArgumentException.class,
                () -> IconMipmapGenerator.generateMipmaps(nonSquare),
                "Non-square input rejected by generateMipmaps");
    }

    private void testGenerateMipmapsWithMask() {
        BufferedImage solid = TestAssert.createSolidRgbImage(256, 256, new Color(30, 150, 220));
        IconMaskSpec circle = IconMaskSpec.of(IconMaskShape.CIRCLE);
        List<BufferedImage> mipmaps = IconMipmapGenerator.generateMipmaps(solid, circle);
        assertEquals(7, mipmaps.size(), "7 masked mipmaps");
        for (BufferedImage frame : mipmaps) {
            int s = frame.getWidth();
            assertEquals(0, (frame.getRGB(0, 0) >>> 24) & 0xFF, "Corner masked transparent at " + s + "px");
            assertEquals(255, (frame.getRGB(s / 2, s / 2) >>> 24) & 0xFF, "Center opaque at " + s + "px");
        }
    }

    private void testCropForIconAndSpecValidation() {
        BufferedImage wide = TestAssert.createTestRgbaImage(200, 100, Color.BLUE);

        // Auto-centered crop -> 100x100 from x=50..149
        BufferedImage centered = IconMipmapGenerator.cropForIcon(wide, null);
        assertEquals(100, centered.getWidth(), "Auto-centered width");
        assertEquals(100, centered.getHeight(), "Auto-centered height");

        // Explicit right-side crop -> entirely opaque blue
        Rectangle mutableRect = new Rectangle(120, 10, 60, 60);
        IconSourceSpec spec = IconSourceSpec.cropped(Path.of("sample.png"), mutableRect);
        mutableRect.setBounds(0, 0, 10, 10); // Mutating caller's rect must not affect spec
        assertEquals(new Rectangle(120, 10, 60, 60), spec.cropBounds(), "Spec defensively copies cropBounds");
        assertFalse(spec.isAutoCentered(), "Cropped spec is not auto-centered");

        BufferedImage cropped = IconMipmapGenerator.cropForIcon(wide, spec.cropBounds());
        assertEquals(60, cropped.getWidth(), "Explicit crop width");
        assertEquals(Color.BLUE.getRGB(), cropped.getRGB(30, 30), "Explicit right-side pixel is blue");

        assertTrue(IconSourceSpec.autoCentered(Path.of("a.png")).isAutoCentered(), "Auto-centered flag");
        assertEquals(IconMaskSpec.none(), IconSourceSpec.autoCentered(Path.of("a.png")).maskSpec(), "Default maskSpec is none");
        IconMaskSpec squircle = IconMaskSpec.of(IconMaskShape.SQUIRCLE, 22, 10);
        IconSourceSpec withMask = IconSourceSpec.autoCentered(Path.of("a.png"), squircle);
        assertEquals(squircle, withMask.maskSpec(), "autoCentered(path, maskSpec)");
        IconSourceSpec croppedMask = IconSourceSpec.cropped(Path.of("a.png"), new Rectangle(0, 0, 20, 20), squircle);
        assertEquals(squircle, croppedMask.maskSpec(), "cropped(path, rect, maskSpec)");
        assertEquals(IconMaskSpec.of(IconMaskShape.CIRCLE),
                withMask.withMaskSpec(IconMaskSpec.of(IconMaskShape.CIRCLE)).maskSpec(),
                "withMaskSpec updates maskSpec");
        assertThrows(IllegalArgumentException.class,
                () -> IconSourceSpec.cropped(Path.of("a.png"), new Rectangle(0, 0, 40, 30)),
                "Non-square crop rejected");
        assertThrows(IllegalArgumentException.class,
                () -> IconSourceSpec.cropped(Path.of("a.png"), new Rectangle(-1, 0, 20, 20)),
                "Negative origin rejected");
    }
}
