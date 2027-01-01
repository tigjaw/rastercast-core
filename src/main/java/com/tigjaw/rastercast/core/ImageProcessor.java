package com.tigjaw.rastercast.core;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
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

    private static final double SQUIRCLE_EXPONENT = 5.0;
    private static final int SQUIRCLE_SAMPLES = 256;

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
     * Computes target image dimensions for {@code sourceWidth} x {@code sourceHeight} under {@code spec}.
     */
    public static Dimension computeTargetDimensions(int sourceWidth, int sourceHeight, ResizeSpec spec) {
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            throw new IllegalArgumentException(
                    "Source dimensions must be positive: " + sourceWidth + "x" + sourceHeight);
        }
        if (spec == null || spec.mode() == ResizeMode.NONE) {
            return new Dimension(sourceWidth, sourceHeight);
        }

        switch (spec.mode()) {
            case FIT_WITHIN: {
                int maxW = spec.maxWidth();
                int maxH = spec.maxHeight();
                double scale = Math.min((double) maxW / sourceWidth, (double) maxH / sourceHeight);
                if (!spec.allowUpscale() && scale >= 1.0) {
                    return new Dimension(sourceWidth, sourceHeight);
                }
                int targetW = Math.min(maxW, Math.max(1, (int) Math.round(sourceWidth * scale)));
                int targetH = Math.min(maxH, Math.max(1, (int) Math.round(sourceHeight * scale)));
                return new Dimension(targetW, targetH);
            }
            case MAX_EDGE: {
                int longest = Math.max(sourceWidth, sourceHeight);
                double scale = (double) spec.maxEdge() / longest;
                if (!spec.allowUpscale() && scale >= 1.0) {
                    return new Dimension(sourceWidth, sourceHeight);
                }
                int targetW = Math.min(spec.maxEdge(), Math.max(1, (int) Math.round(sourceWidth * scale)));
                int targetH = Math.min(spec.maxEdge(), Math.max(1, (int) Math.round(sourceHeight * scale)));
                return new Dimension(targetW, targetH);
            }
            case MAX_WIDTH: {
                double scale = (double) spec.maxWidth() / sourceWidth;
                if (!spec.allowUpscale() && scale >= 1.0) {
                    return new Dimension(sourceWidth, sourceHeight);
                }
                long rawH = Math.max(1L, Math.round(sourceHeight * scale));
                if (rawH > ResizeSpec.MAX_DIMENSION) {
                    throw new IllegalArgumentException(
                            "Scaled dimensions " + spec.maxWidth() + "x" + rawH
                                    + " exceed maximum supported size of " + ResizeSpec.MAX_DIMENSION);
                }
                return new Dimension(spec.maxWidth(), (int) rawH);
            }
            case MAX_HEIGHT: {
                double scale = (double) spec.maxHeight() / sourceHeight;
                if (!spec.allowUpscale() && scale >= 1.0) {
                    return new Dimension(sourceWidth, sourceHeight);
                }
                long rawW = Math.max(1L, Math.round(sourceWidth * scale));
                if (rawW > ResizeSpec.MAX_DIMENSION) {
                    throw new IllegalArgumentException(
                            "Scaled dimensions " + rawW + "x" + spec.maxHeight()
                                    + " exceed maximum supported size of " + ResizeSpec.MAX_DIMENSION);
                }
                return new Dimension((int) rawW, spec.maxHeight());
            }
            case PERCENTAGE: {
                int percent = spec.percentage();
                if (percent == 100 || (percent > 100 && !spec.allowUpscale())) {
                    return new Dimension(sourceWidth, sourceHeight);
                }
                double factor = percent / 100.0;
                long rawW = Math.max(1L, Math.round(sourceWidth * factor));
                long rawH = Math.max(1L, Math.round(sourceHeight * factor));
                if (rawW > ResizeSpec.MAX_DIMENSION || rawH > ResizeSpec.MAX_DIMENSION) {
                    throw new IllegalArgumentException(
                            "Scaled dimensions " + rawW + "x" + rawH
                                    + " exceed maximum supported size of " + ResizeSpec.MAX_DIMENSION);
                }
                return new Dimension((int) rawW, (int) rawH);
            }
            default:
                return new Dimension(sourceWidth, sourceHeight);
        }
    }

    /**
     * Resizes {@code source} according to {@code spec}, returning {@code source} unchanged if
     * resizing is inactive or target dimensions match source dimensions.
     */
    public static BufferedImage resize(BufferedImage source, ResizeSpec spec) {
        Objects.requireNonNull(source, "source must not be null");
        if (spec == null || !spec.isActive()) {
            return source;
        }
        Dimension target = computeTargetDimensions(source.getWidth(), source.getHeight(), spec);
        if (target.width == source.getWidth() && target.height == source.getHeight()) {
            return source;
        }
        return resize(source, target.width, target.height);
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
     * Builds the vector silhouette shape for {@code maskSpec} within the given bounding rectangle.
     */
    public static Shape createMaskShape(
            double x,
            double y,
            double width,
            double height,
            IconMaskSpec maskSpec) {
        Objects.requireNonNull(maskSpec, "maskSpec must not be null");
        if (!Double.isFinite(width) || !Double.isFinite(height) || width <= 0.0 || height <= 0.0) {
            throw new IllegalArgumentException(
                    "Mask bounds must have finite positive dimensions: " + width + "x" + height);
        }

        double padX = width * (maskSpec.paddingPercent() / 100.0);
        double padY = height * (maskSpec.paddingPercent() / 100.0);
        double innerX = x + padX;
        double innerY = y + padY;
        double innerW = Math.max(1.0, width - 2.0 * padX);
        double innerH = Math.max(1.0, height - 2.0 * padY);

        switch (maskSpec.shape()) {
            case NONE:
                return new Rectangle2D.Double(innerX, innerY, innerW, innerH);
            case ROUNDED_RECT: {
                int radiusPct = maskSpec.cornerRadiusPercent();
                if (radiusPct == 0) {
                    return new Rectangle2D.Double(innerX, innerY, innerW, innerH);
                }
                double arc = Math.min(innerW, innerH) * (radiusPct / 50.0);
                return new RoundRectangle2D.Double(innerX, innerY, innerW, innerH, arc, arc);
            }
            case CIRCLE:
                return new Ellipse2D.Double(innerX, innerY, innerW, innerH);
            case SQUIRCLE:
                return createSquirclePath(innerX, innerY, innerW, innerH);
            default:
                throw new IllegalStateException("Unhandled IconMaskShape: " + maskSpec.shape());
        }
    }

    /**
     * Renders {@code squareSource} into a {@code targetSize} x {@code targetSize} ARGB icon image
     * with {@code maskSpec} silhouette clipping and padding applied.
     */
    public static BufferedImage renderMaskedIcon(
            BufferedImage squareSource,
            int targetSize,
            IconMaskSpec maskSpec) {
        Objects.requireNonNull(squareSource, "squareSource must not be null");
        Objects.requireNonNull(maskSpec, "maskSpec must not be null");
        int srcW = squareSource.getWidth();
        int srcH = squareSource.getHeight();
        if (srcW <= 0 || srcH <= 0 || srcW != srcH) {
            throw new IllegalArgumentException(
                    "squareSource must be a positive square image, got " + srcW + "x" + srcH);
        }
        if (targetSize <= 0) {
            throw new IllegalArgumentException("targetSize must be positive, got " + targetSize);
        }

        if (maskSpec.isIdentity()) {
            return targetSize == srcW ? toArgb(squareSource) : resize(squareSource, targetSize, targetSize);
        }

        double inset = targetSize * (maskSpec.paddingPercent() / 100.0);
        double innerSize = Math.max(1.0, targetSize - 2.0 * inset);
        int preDim = Math.max(1, (int) Math.ceil(innerSize));
        BufferedImage artwork = preDim == srcW ? squareSource : resize(squareSource, preDim, preDim);

        BufferedImage output = new BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = output.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            Shape maskShape = createMaskShape(0.0, 0.0, targetSize, targetSize, maskSpec);
            g.setComposite(AlphaComposite.Src);
            g.setColor(Color.WHITE);
            g.fill(maskShape);

            g.setComposite(AlphaComposite.SrcIn);
            if (maskSpec.paddingPercent() == 0 && artwork.getWidth() == targetSize) {
                g.drawImage(artwork, 0, 0, null);
            } else {
                AffineTransform transform = new AffineTransform();
                transform.translate(inset, inset);
                transform.scale(innerSize / artwork.getWidth(), innerSize / artwork.getHeight());
                g.drawImage(artwork, transform, null);
            }
        } finally {
            g.dispose();
        }
        return output;
    }

    /**
     * Applies {@code maskSpec} to {@code squareSource} at its native square size.
     */
    public static BufferedImage applyIconMask(BufferedImage squareSource, IconMaskSpec maskSpec) {
        Objects.requireNonNull(squareSource, "squareSource must not be null");
        return renderMaskedIcon(squareSource, squareSource.getWidth(), maskSpec);
    }

    private static Path2D.Double createSquirclePath(double x, double y, double width, double height) {
        double cx = x + width / 2.0;
        double cy = y + height / 2.0;
        double rx = width / 2.0;
        double ry = height / 2.0;
        double exp = 2.0 / SQUIRCLE_EXPONENT;

        Path2D.Double path = new Path2D.Double();
        for (int i = 0; i < SQUIRCLE_SAMPLES; i++) {
            double theta = (2.0 * Math.PI * i) / SQUIRCLE_SAMPLES;
            double cosT = Math.cos(theta);
            double sinT = Math.sin(theta);
            double px = cx + rx * Math.signum(cosT) * Math.pow(Math.abs(cosT), exp);
            double py = cy + ry * Math.signum(sinT) * Math.pow(Math.abs(sinT), exp);
            if (i == 0) {
                path.moveTo(px, py);
            } else {
                path.lineTo(px, py);
            }
        }
        path.closePath();
        return path;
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

        int origW = source.getWidth();
        int origH = source.getHeight();
        BufferedImage working = resize(source, options.resizeSpec());
        boolean dimensionsChanged = working.getWidth() != origW || working.getHeight() != origH;

        String note = null;
        if (dimensionsChanged) {
            note = "resized from " + origW + "x" + origH
                    + " to " + working.getWidth() + "x" + working.getHeight();
        }
        if (options.hasExplicitLossyQuality()) {
            String qualityNote = "quality " + Math.round(options.compressionQuality() * 100f) + "%";
            note = appendNote(note, qualityNote);
        }

        switch (target) {
            case JPG:
            case BMP:
                return new PreparedImage(
                        flattenToRgb(working, options.alphaBackground()),
                        note,
                        dimensionsChanged);

            case ICO: {
                PreparedImage icoPrep = prepareForIco(working, options.icoOversizePolicy());
                boolean finalDimsChanged = dimensionsChanged || icoPrep.dimensionsChanged();
                return new PreparedImage(
                        icoPrep.image(),
                        appendNote(note, icoPrep.note()),
                        finalDimsChanged);
            }

            case PNG:
            case GIF:
            case TIF: {
                BufferedImage prepared = working.getType() == BufferedImage.TYPE_CUSTOM
                        ? toArgb(working)
                        : working;
                return new PreparedImage(prepared, note, dimensionsChanged);
            }

            default:
                throw new IllegalStateException("Unhandled image format: " + target);
        }
    }

    private static PreparedImage prepareForIco(BufferedImage source, IcoOversizePolicy policy) {
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage working = source;
        String note = null;
        boolean dimsChanged = false;

        if (width > MAX_ICO_DIMENSION || height > MAX_ICO_DIMENSION) {
            if (policy == IcoOversizePolicy.REJECT) {
                throw new IllegalArgumentException(
                        "Image dimensions " + width + "x" + height
                                + " exceed maximum ICO size of "
                                + MAX_ICO_DIMENSION + "x" + MAX_ICO_DIMENSION);
            }
            working = scaleToFit(source, MAX_ICO_DIMENSION, MAX_ICO_DIMENSION);
            dimsChanged = working.getWidth() != width || working.getHeight() != height;
            note = "scaled from " + width + "x" + height
                    + " to " + working.getWidth() + "x" + working.getHeight() + " for ICO";
        }

        return new PreparedImage(toArgb(working), note, dimsChanged);
    }

    private static String appendNote(String first, String second) {
        if (first == null || first.isEmpty()) {
            return second;
        }
        if (second == null || second.isEmpty()) {
            return first;
        }
        return first + ", " + second;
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
        private final boolean dimensionsChanged;

        PreparedImage(BufferedImage image, String note, boolean dimensionsChanged) {
            this.image = Objects.requireNonNull(image, "image must not be null");
            this.note = note;
            this.dimensionsChanged = dimensionsChanged;
        }

        BufferedImage image() {
            return image;
        }

        String note() {
            return note;
        }

        boolean dimensionsChanged() {
            return dimensionsChanged;
        }
    }
}
