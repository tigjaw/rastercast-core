package com.tigjaw.rastercast.core;

import java.util.Objects;

/**
 * Immutable specification describing how source images should be resized during conversion.
 */
public final class ResizeSpec {

    public static final int MIN_DIMENSION = 1;
    public static final int MAX_DIMENSION = 16384;
    public static final int MIN_PERCENTAGE = 1;
    public static final int MAX_PERCENTAGE = 400;

    private static final ResizeSpec NONE_INSTANCE = new ResizeSpec(ResizeMode.NONE, 0, 0, 0, 100, false);

    private final ResizeMode mode;
    private final int maxWidth;
    private final int maxHeight;
    private final int maxEdge;
    private final int percentage;
    private final boolean allowUpscale;

    private ResizeSpec(
            ResizeMode mode,
            int maxWidth,
            int maxHeight,
            int maxEdge,
            int percentage,
            boolean allowUpscale) {
        this.mode = Objects.requireNonNull(mode, "mode must not be null");
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.maxEdge = maxEdge;
        this.percentage = percentage;
        this.allowUpscale = allowUpscale;
    }

    /**
     * Returns a specification that preserves original image dimensions.
     */
    public static ResizeSpec none() {
        return NONE_INSTANCE;
    }

    /**
     * Creates a bounding-box resize specification without upscaling.
     */
    public static ResizeSpec fitWithin(int maxWidth, int maxHeight) {
        return fitWithin(maxWidth, maxHeight, false);
    }

    /**
     * Creates a bounding-box resize specification fitting proportionally within
     * {@code maxWidth} x {@code maxHeight}.
     */
    public static ResizeSpec fitWithin(int maxWidth, int maxHeight, boolean allowUpscale) {
        validateDimension("maxWidth", maxWidth);
        validateDimension("maxHeight", maxHeight);
        return new ResizeSpec(ResizeMode.FIT_WITHIN, maxWidth, maxHeight, 0, 100, allowUpscale);
    }

    /**
     * Creates a longest-edge resize specification without upscaling.
     */
    public static ResizeSpec maxEdge(int maxEdge) {
        return maxEdge(maxEdge, false);
    }

    /**
     * Creates a longest-edge resize specification limiting {@code max(width, height)} to {@code maxEdge}.
     */
    public static ResizeSpec maxEdge(int maxEdge, boolean allowUpscale) {
        validateDimension("maxEdge", maxEdge);
        return new ResizeSpec(ResizeMode.MAX_EDGE, 0, 0, maxEdge, 100, allowUpscale);
    }

    /**
     * Creates a max-width resize specification without upscaling.
     */
    public static ResizeSpec maxWidth(int maxWidth) {
        return maxWidth(maxWidth, false);
    }

    /**
     * Creates a max-width resize specification scaling height proportionally.
     */
    public static ResizeSpec maxWidth(int maxWidth, boolean allowUpscale) {
        validateDimension("maxWidth", maxWidth);
        return new ResizeSpec(ResizeMode.MAX_WIDTH, maxWidth, 0, 0, 100, allowUpscale);
    }

    /**
     * Creates a max-height resize specification without upscaling.
     */
    public static ResizeSpec maxHeight(int maxHeight) {
        return maxHeight(maxHeight, false);
    }

    /**
     * Creates a max-height resize specification scaling width proportionally.
     */
    public static ResizeSpec maxHeight(int maxHeight, boolean allowUpscale) {
        validateDimension("maxHeight", maxHeight);
        return new ResizeSpec(ResizeMode.MAX_HEIGHT, 0, maxHeight, 0, 100, allowUpscale);
    }

    /**
     * Creates a percentage resize specification where values above 100% naturally upscale.
     */
    public static ResizeSpec percentage(int percent) {
        return percentage(percent, true);
    }

    /**
     * Creates a percentage resize specification scaling both axes by {@code percent}%.
     */
    public static ResizeSpec percentage(int percent, boolean allowUpscale) {
        if (percent < MIN_PERCENTAGE || percent > MAX_PERCENTAGE) {
            throw new IllegalArgumentException(
                    "percent must be between " + MIN_PERCENTAGE + " and " + MAX_PERCENTAGE + ", got " + percent);
        }
        return new ResizeSpec(ResizeMode.PERCENTAGE, 0, 0, 0, percent, allowUpscale);
    }

    private static void validateDimension(String name, int value) {
        if (value < MIN_DIMENSION || value > MAX_DIMENSION) {
            throw new IllegalArgumentException(
                    name + " must be between " + MIN_DIMENSION + " and " + MAX_DIMENSION + ", got " + value);
        }
    }

    public ResizeMode mode() {
        return mode;
    }

    public int maxWidth() {
        return maxWidth;
    }

    public int maxHeight() {
        return maxHeight;
    }

    public int maxEdge() {
        return maxEdge;
    }

    public int percentage() {
        return percentage;
    }

    public boolean allowUpscale() {
        return allowUpscale;
    }

    /**
     * Returns {@code true} if this specification may modify image dimensions.
     */
    public boolean isActive() {
        switch (mode) {
            case FIT_WITHIN:
            case MAX_EDGE:
            case MAX_WIDTH:
            case MAX_HEIGHT:
                return true;
            case PERCENTAGE:
                return percentage < 100 || (percentage > 100 && allowUpscale);
            case NONE:
            default:
                return false;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof ResizeSpec)) {
            return false;
        }
        ResizeSpec that = (ResizeSpec) o;
        return maxWidth == that.maxWidth
                && maxHeight == that.maxHeight
                && maxEdge == that.maxEdge
                && percentage == that.percentage
                && allowUpscale == that.allowUpscale
                && mode == that.mode;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mode, maxWidth, maxHeight, maxEdge, percentage, allowUpscale);
    }

    @Override
    public String toString() {
        switch (mode) {
            case NONE:
                return "ResizeSpec[NONE]";
            case FIT_WITHIN:
                return "ResizeSpec[FIT_WITHIN " + maxWidth + "x" + maxHeight
                        + (allowUpscale ? ", allowUpscale=true" : "") + "]";
            case MAX_EDGE:
                return "ResizeSpec[MAX_EDGE " + maxEdge
                        + (allowUpscale ? ", allowUpscale=true" : "") + "]";
            case MAX_WIDTH:
                return "ResizeSpec[MAX_WIDTH " + maxWidth
                        + (allowUpscale ? ", allowUpscale=true" : "") + "]";
            case MAX_HEIGHT:
                return "ResizeSpec[MAX_HEIGHT " + maxHeight
                        + (allowUpscale ? ", allowUpscale=true" : "") + "]";
            case PERCENTAGE:
                return "ResizeSpec[PERCENTAGE " + percentage + "%"
                        + (allowUpscale ? ", allowUpscale=true" : "") + "]";
            default:
                return "ResizeSpec[" + mode + "]";
        }
    }
}
