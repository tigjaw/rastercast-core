package com.tigjaw.rastercast.core;

import java.util.Objects;

/**
 * Immutable configuration describing an icon silhouette mask shape, corner radius, and padding.
 */
public final class IconMaskSpec {

    public static final int DEFAULT_CORNER_RADIUS_PERCENT = 22;
    public static final int MIN_CORNER_RADIUS_PERCENT = 0;
    public static final int MAX_CORNER_RADIUS_PERCENT = 50;

    public static final int DEFAULT_PADDING_PERCENT = 0;
    public static final int MIN_PADDING_PERCENT = 0;
    public static final int MAX_PADDING_PERCENT = 25;

    private static final IconMaskSpec NONE_INSTANCE =
            new IconMaskSpec(IconMaskShape.NONE, DEFAULT_CORNER_RADIUS_PERCENT, DEFAULT_PADDING_PERCENT);

    private final IconMaskShape shape;
    private final int cornerRadiusPercent;
    private final int paddingPercent;

    private IconMaskSpec(IconMaskShape shape, int cornerRadiusPercent, int paddingPercent) {
        this.shape = Objects.requireNonNull(shape, "shape must not be null");
        if (cornerRadiusPercent < MIN_CORNER_RADIUS_PERCENT || cornerRadiusPercent > MAX_CORNER_RADIUS_PERCENT) {
            throw new IllegalArgumentException(
                    "cornerRadiusPercent must be between " + MIN_CORNER_RADIUS_PERCENT
                            + " and " + MAX_CORNER_RADIUS_PERCENT + ", got " + cornerRadiusPercent);
        }
        if (paddingPercent < MIN_PADDING_PERCENT || paddingPercent > MAX_PADDING_PERCENT) {
            throw new IllegalArgumentException(
                    "paddingPercent must be between " + MIN_PADDING_PERCENT
                            + " and " + MAX_PADDING_PERCENT + ", got " + paddingPercent);
        }
        this.cornerRadiusPercent = cornerRadiusPercent;
        this.paddingPercent = paddingPercent;
    }

    /**
     * Returns the identity mask specification (full square, no padding).
     */
    public static IconMaskSpec none() {
        return NONE_INSTANCE;
    }

    /**
     * Creates a mask specification with default corner radius and zero padding.
     */
    public static IconMaskSpec of(IconMaskShape shape) {
        return of(shape, DEFAULT_CORNER_RADIUS_PERCENT, DEFAULT_PADDING_PERCENT);
    }

    /**
     * Creates a mask specification with explicit shape, corner radius percentage, and padding percentage.
     */
    public static IconMaskSpec of(IconMaskShape shape, int cornerRadiusPercent, int paddingPercent) {
        Objects.requireNonNull(shape, "shape must not be null");
        if (shape == IconMaskShape.NONE
                && cornerRadiusPercent == DEFAULT_CORNER_RADIUS_PERCENT
                && paddingPercent == DEFAULT_PADDING_PERCENT) {
            return NONE_INSTANCE;
        }
        return new IconMaskSpec(shape, cornerRadiusPercent, paddingPercent);
    }

    public IconMaskSpec withShape(IconMaskShape newShape) {
        return of(newShape, cornerRadiusPercent, paddingPercent);
    }

    public IconMaskSpec withCornerRadiusPercent(int newCornerRadiusPercent) {
        return of(shape, newCornerRadiusPercent, paddingPercent);
    }

    public IconMaskSpec withPaddingPercent(int newPaddingPercent) {
        return of(shape, cornerRadiusPercent, newPaddingPercent);
    }

    public IconMaskShape shape() {
        return shape;
    }

    public int cornerRadiusPercent() {
        return cornerRadiusPercent;
    }

    public int paddingPercent() {
        return paddingPercent;
    }

    /**
     * Returns {@code true} if applying this mask produces an unmodified full-bleed square.
     */
    public boolean isIdentity() {
        return paddingPercent == 0
                && (shape == IconMaskShape.NONE
                        || (shape == IconMaskShape.ROUNDED_RECT && cornerRadiusPercent == 0));
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof IconMaskSpec)) {
            return false;
        }
        IconMaskSpec that = (IconMaskSpec) o;
        return cornerRadiusPercent == that.cornerRadiusPercent
                && paddingPercent == that.paddingPercent
                && shape == that.shape;
    }

    @Override
    public int hashCode() {
        return Objects.hash(shape, cornerRadiusPercent, paddingPercent);
    }

    @Override
    public String toString() {
        return "IconMaskSpec[shape=" + shape
                + ", cornerRadiusPercent=" + cornerRadiusPercent
                + ", paddingPercent=" + paddingPercent + "]";
    }
}
