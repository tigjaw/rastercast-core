package com.tigjaw.rastercast.core;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Objects;

/**
 * Pure image preparation and transformation utilities for RasterCast.
 * <p>
 * All {@link Graphics2D} instances created by this class are disposed in {@code finally} blocks.
 */
public final class ImageProcessor {

    /**
     * Maximum width or height supported by standard ICO directory entries.
     */
    public static final int MAX_ICO_DIMENSION = 256;

    private ImageProcessor() {
    }

    /**
     * Flattens an image (potentially containing transparency) onto an opaque
     * {@link BufferedImage#TYPE_INT_RGB} canvas filled with {@code background}.
     */
    public static BufferedImage flattenToRgb(BufferedImage source, Color background) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(background, "background must not be null");

        BufferedImage rgb = new BufferedImage(
                source.getWidth(),
                source.getHeight(),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        try {
            g.setColor(background);
            g.fillRect(0, 0, source.getWidth(), source.getHeight());
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return rgb;
    }

    /**
     * Ensures the returned image uses {@link BufferedImage#TYPE_INT_ARGB}.
     * Returns {@code source} directly if it is already {@code TYPE_INT_ARGB}.
     */
    public static BufferedImage toArgb(BufferedImage source) {
        Objects.requireNonNull(source, "source must not be null");
        if (source.getType() == BufferedImage.TYPE_INT_ARGB) {
            return source;
        }
        BufferedImage argb = new BufferedImage(
                source.getWidth(),
                source.getHeight(),
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = argb.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.drawImage(source, 0, 0, null);
        } finally {
            g.dispose();
        }
        return argb;
    }

    /**
     * Proportionally scales {@code source} down so both width and height fit within
     * {@code maxWidth} x {@code maxHeight}. Returns {@code source} unchanged if it already fits.
     */
    public static BufferedImage scaleToFit(BufferedImage source, int maxWidth, int maxHeight) {
        Objects.requireNonNull(source, "source must not be null");
        if (maxWidth <= 0 || maxHeight <= 0) {
            throw new IllegalArgumentException(
                    "maxWidth and maxHeight must be positive: " + maxWidth + "x" + maxHeight);
        }

        int width = source.getWidth();
        int height = source.getHeight();
        if (width <= maxWidth && height <= maxHeight) {
            return source;
        }

        double scale = Math.min((double) maxWidth / width, (double) maxHeight / height);
        int targetWidth = Math.min(maxWidth, Math.max(1, (int) Math.round(width * scale)));
        int targetHeight = Math.min(maxHeight, Math.max(1, (int) Math.round(height * scale)));
        return resize(source, targetWidth, targetHeight);
    }

    /**
     * Resizes {@code source} to exact dimensions {@code targetWidth} x {@code targetHeight}
     * using progressive multi-step halving when downscaling by more than 2x for sharp results.
     */
    public static BufferedImage resize(BufferedImage source, int targetWidth, int targetHeight) {
        Objects.requireNonNull(source, "source must not be null");
        if (targetWidth <= 0 || targetHeight <= 0) {
            throw new IllegalArgumentException(
                    "targetWidth and targetHeight must be positive: " + targetWidth + "x" + targetHeight);
        }
        if (source.getWidth() == targetWidth
                && source.getHeight() == targetHeight
                && source.getType() == BufferedImage.TYPE_INT_ARGB) {
            return source;
        }

        BufferedImage current = source;
        int curWidth = source.getWidth();
        int curHeight = source.getHeight();

        // Progressive halving for large downscales preserves fine detail and avoids aliasing
        while (curWidth > (long) targetWidth * 2L || curHeight > (long) targetHeight * 2L) {
            int nextWidth = curWidth > (long) targetWidth * 2L ? Math.max(targetWidth, curWidth / 2) : curWidth;
            int nextHeight = curHeight > (long) targetHeight * 2L ? Math.max(targetHeight, curHeight / 2) : curHeight;
            current = drawScaled(current, nextWidth, nextHeight);
            curWidth = nextWidth;
            curHeight = nextHeight;
        }

        if (curWidth != targetWidth || curHeight != targetHeight
                || current.getType() != BufferedImage.TYPE_INT_ARGB) {
            current = drawScaled(current, targetWidth, targetHeight);
        }
        return current;
    }

    /**
     * Crops a square region defined by {@code cropBounds} from {@code source} into a new
     * {@link BufferedImage#TYPE_INT_ARGB} image.
     */
    public static BufferedImage cropSquare(BufferedImage source, Rectangle cropBounds) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(cropBounds, "cropBounds must not be null");
        if (cropBounds.width <= 0 || cropBounds.height <= 0) {
            throw new IllegalArgumentException("cropBounds must have positive dimensions: " + cropBounds);
        }
        if (cropBounds.width != cropBounds.height) {
            throw new IllegalArgumentException(
                    "cropBounds must be square, got " + cropBounds.width + "x" + cropBounds.height);
        }
        if (cropBounds.x < 0
                || cropBounds.y < 0
                || (long) cropBounds.x + cropBounds.width > source.getWidth()
                || (long) cropBounds.y + cropBounds.height > source.getHeight()) {
            throw new IllegalArgumentException(
                    "cropBounds " + cropBounds + " exceeds source image bounds "
                            + source.getWidth() + "x" + source.getHeight());
        }

        BufferedImage cropped = new BufferedImage(
                cropBounds.width,
                cropBounds.height,
                BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = cropped.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.drawImage(
                    source,
                    0, 0, cropBounds.width, cropBounds.height,
                    cropBounds.x, cropBounds.y,
                    cropBounds.x + cropBounds.width,
                    cropBounds.y + cropBounds.height,
                    null);
        } finally {
            g.dispose();
        }
        return cropped;
    }

    /**
     * Crops the largest centered square from {@code source}.
     */
    public static BufferedImage cropCenterSquare(BufferedImage source) {
        Objects.requireNonNull(source, "source must not be null");
        int width = source.getWidth();
        int height = source.getHeight();
        int side = Math.min(width, height);
        int x = (width - side) / 2;
        int y = (height - side) / 2;
        return cropSquare(source, new Rectangle(x, y, side, side));
    }

    /**
     * Prepares {@code source} for encoding into {@code target} according to {@code options}.
     */
    static PreparedImage prepareForFormat(
            BufferedImage source,
            ImageFormat target,
            ConversionOptions options) {
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(options, "options must not be null");

        switch (target) {
            case JPG:
            case BMP:
                return new PreparedImage(flattenToRgb(source, options.alphaBackground()), null);

            case ICO:
                return prepareForIco(source, options.icoOversizePolicy());

            case PNG:
            case GIF:
            case TIF:
                BufferedImage prepared = source.getType() == BufferedImage.TYPE_CUSTOM
                        ? toArgb(source)
                        : source;
                return new PreparedImage(prepared, null);

            default:
                throw new IllegalStateException("Unhandled image format: " + target);
        }
    }

    private static PreparedImage prepareForIco(BufferedImage source, IcoOversizePolicy policy) {
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage working = source;
        String note = null;

        if (width > MAX_ICO_DIMENSION || height > MAX_ICO_DIMENSION) {
            if (policy == IcoOversizePolicy.REJECT) {
                throw new IllegalArgumentException(
                        "Image dimensions " + width + "x" + height
                                + " exceed maximum ICO size of "
                                + MAX_ICO_DIMENSION + "x" + MAX_ICO_DIMENSION);
            }
            working = scaleToFit(source, MAX_ICO_DIMENSION, MAX_ICO_DIMENSION);
            note = "scaled from " + width + "x" + height
                    + " to " + working.getWidth() + "x" + working.getHeight() + " for ICO";
        }

        return new PreparedImage(toArgb(working), note);
    }

    private static BufferedImage drawScaled(BufferedImage source, int width, int height) {
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scaled.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(source, 0, 0, width, height, null);
        } finally {
            g.dispose();
        }
        return scaled;
    }

    /**
     * Package-private container holding a format-prepared image and an optional processing note.
     */
    static final class PreparedImage {
        private final BufferedImage image;
        private final String note;

        PreparedImage(BufferedImage image, String note) {
            this.image = Objects.requireNonNull(image, "image must not be null");
            this.note = note;
        }

        BufferedImage image() {
            return image;
        }

        String note() {
            return note;
        }
    }
}
