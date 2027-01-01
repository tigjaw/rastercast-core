package com.tigjaw.rastercast.core;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Generates standard non-upscaled Windows icon mipmap pyramids from square cropped images.
 */
public final class IconMipmapGenerator {

    /**
     * Standard Windows icon sizes in ascending order.
     */
    public static final List<Integer> STANDARD_SIZES = List.of(16, 24, 32, 48, 64, 128, 256);

    private IconMipmapGenerator() {
    }

    /**
     * Computes the target icon frame sizes for a square crop of side {@code squareSide}.
     * Never upscales: returns every size in {@link #STANDARD_SIZES} that is {@code <= squareSide},
     * or a single-element list {@code [squareSide]} when {@code squareSide < 16}.
     */
    public static List<Integer> targetSizesFor(int squareSide) {
        if (squareSide <= 0) {
            throw new IllegalArgumentException("squareSide must be positive, got: " + squareSide);
        }
        List<Integer> sizes = new ArrayList<>();
        for (int standard : STANDARD_SIZES) {
            if (standard <= squareSide) {
                sizes.add(standard);
            }
        }
        if (sizes.isEmpty()) {
            return List.of(squareSide);
        }
        return List.copyOf(sizes);
    }

    /**
     * Crops {@code source} to a square using {@code cropBounds} if provided, or the largest
     * centered square when {@code cropBounds} is {@code null}.
     */
    public static BufferedImage cropForIcon(BufferedImage source, Rectangle cropBounds) {
        Objects.requireNonNull(source, "source must not be null");
        if (cropBounds == null) {
            return ImageProcessor.cropCenterSquare(source);
        }
        return ImageProcessor.cropSquare(source, cropBounds);
    }

    /**
     * Generates a non-upscaled list of {@link BufferedImage#TYPE_INT_ARGB} mipmaps in ascending
     * size order from a square {@code croppedSquare} image.
     */
    public static List<BufferedImage> generateMipmaps(BufferedImage croppedSquare) {
        return generateMipmaps(croppedSquare, IconMaskSpec.none());
    }

    /**
     * Generates a non-upscaled list of {@link BufferedImage#TYPE_INT_ARGB} mipmaps in ascending
     * size order from a square {@code croppedSquare} image, applying {@code maskSpec} per mipmap.
     */
    public static List<BufferedImage> generateMipmaps(BufferedImage croppedSquare, IconMaskSpec maskSpec) {
        Objects.requireNonNull(croppedSquare, "croppedSquare must not be null");
        IconMaskSpec effectiveMask = maskSpec != null ? maskSpec : IconMaskSpec.none();
        int width = croppedSquare.getWidth();
        int height = croppedSquare.getHeight();
        if (width <= 0 || height <= 0 || width != height) {
            throw new IllegalArgumentException(
                    "croppedSquare must be a positive square image, got " + width + "x" + height);
        }

        List<Integer> targetSizes = targetSizesFor(width);
        List<BufferedImage> mipmaps = new ArrayList<>(targetSizes.size());
        for (int size : targetSizes) {
            mipmaps.add(ImageProcessor.renderMaskedIcon(croppedSquare, size, effectiveMask));
        }
        return List.copyOf(mipmaps);
    }
}
