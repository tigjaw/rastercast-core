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

    private static final ResizeSpec NONE_INSTANCE = new ResizeSpec(ResizeMode.NONE, 0, 0, 100, false);

    private final ResizeMode mode;
    private final int maxWidth;
    private final int maxHeight;
    private final int percentage;
    private final boolean allowUpscale;

    private ResizeSpec(
            ResizeMode mode,
            int maxWidth,
            int maxHeight,
            int percentage,
            boolean allowUpscale) {
        this.mode = Objects.requireNonNull(mode, "mode must not be null");
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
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
        if (maxWidth < MIN_DIMENSION || maxWidth > MAX_DIMENSION) {
            throw new IllegalArgumentException(
                    "maxWidth must be between " + MIN_DIMENSION + " and " + MAX_DIMENSION + ", got " + maxWidth);
        }
        if (maxHeight < MIN_DIMENSION || maxHeight > MAX_DIMENSION) {
            throw new IllegalArgumentException(
                    "maxHeight must be between " + MIN_DIMENSION + " and " + MAX_DIMENSION + ", got " + maxHeight);
        }
        return new ResizeSpec(ResizeMode.FIT_WITHIN, maxWidth, maxHeight, 100, allowUpscale);
    }

    /**
     * Creates a percentage resize specification without upscaling.
     */
    public static ResizeSpec percentage(int percent) {
        return percentage(percent, false);
    }

    /**
     * Creates a percentage resize specification scaling both axes by {@code percent}%.
     */
    public static ResizeSpec percentage(int percent, boolean allowUpscale) {
        if (percent < MIN_PERCENTAGE || percent > MAX_PERCENTAGE) {
            throw new IllegalArgumentException(
                    "percent must be between " + MIN_PERCENTAGE + " and " + MAX_PERCENTAGE + ", got " + percent);
        }
        return new ResizeSpec(ResizeMode.PERCENTAGE, 0, 0, percent, allowUpscale);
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
        if (mode == ResizeMode.FIT_WITHIN) {
            return true;
        }
        if (mode == ResizeMode.PERCENTAGE) {
            return percentage < 100 || (percentage > 100 && allowUpscale);
        }
        return false;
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
                && percentage == that.percentage
                && allowUpscale == that.allowUpscale
                && mode == that.mode;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mode, maxWidth, maxHeight, percentage, allowUpscale);
    }

    @Override
    public String toString() {
        switch (mode) {
            case NONE:
                return "ResizeSpec[NONE]";
            case FIT_WITHIN:
                return "ResizeSpec[FIT_WITHIN " + maxWidth + "x" + maxHeight
                        + (allowUpscale ? ", allowUpscale=true" : "") + "]";
            case PERCENTAGE:
                return "ResizeSpec[PERCENTAGE " + percentage + "%"
                        + (allowUpscale ? ", allowUpscale=true" : "") + "]";
            default:
                return "ResizeSpec[" + mode + "]";
        }
    }
}
