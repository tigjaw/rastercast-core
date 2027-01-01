package com.tigjaw.rastercast.core;

import java.awt.Rectangle;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable input specification for an icon generated from a source raster image.
 * <p>
 * When {@link #cropBounds()} is {@code null}, RasterCast automatically crops the largest
 * centered square from the source image.
 */
public final class IconSourceSpec {

    private final Path sourcePath;
    private final Rectangle cropBounds;
    private final IconMaskSpec maskSpec;

    private IconSourceSpec(Path sourcePath, Rectangle cropBounds, IconMaskSpec maskSpec) {
        this.sourcePath = Objects.requireNonNull(sourcePath, "sourcePath must not be null");
        this.cropBounds = cropBounds != null ? new Rectangle(cropBounds) : null;
        this.maskSpec = Objects.requireNonNull(maskSpec, "maskSpec must not be null");
    }

    /**
     * Creates a specification using an automatic centered square crop and no shape mask.
     */
    public static IconSourceSpec autoCentered(Path sourcePath) {
        return autoCentered(sourcePath, IconMaskSpec.none());
    }

    /**
     * Creates a specification using an automatic centered square crop and the given shape mask.
     */
    public static IconSourceSpec autoCentered(Path sourcePath, IconMaskSpec maskSpec) {
        return new IconSourceSpec(sourcePath, null, maskSpec);
    }

    /**
     * Creates a specification using an explicit square crop region in natural image pixels
     * and no shape mask.
     *
     * @throws IllegalArgumentException if {@code cropBounds} is non-square or has non-positive size
     */
    public static IconSourceSpec cropped(Path sourcePath, Rectangle cropBounds) {
        return cropped(sourcePath, cropBounds, IconMaskSpec.none());
    }

    /**
     * Creates a specification using an explicit square crop region in natural image pixels
     * and the given shape mask.
     *
     * @throws IllegalArgumentException if {@code cropBounds} is non-square or has non-positive size
     */
    public static IconSourceSpec cropped(Path sourcePath, Rectangle cropBounds, IconMaskSpec maskSpec) {
        Objects.requireNonNull(cropBounds, "cropBounds must not be null");
        if (cropBounds.width <= 0 || cropBounds.height <= 0) {
            throw new IllegalArgumentException("cropBounds must have positive dimensions: " + cropBounds);
        }
        if (cropBounds.width != cropBounds.height) {
            throw new IllegalArgumentException(
                    "cropBounds must be square, got " + cropBounds.width + "x" + cropBounds.height);
        }
        if (cropBounds.x < 0 || cropBounds.y < 0) {
            throw new IllegalArgumentException("cropBounds coordinates must be non-negative: " + cropBounds);
        }
        return new IconSourceSpec(sourcePath, cropBounds, maskSpec);
    }

    /**
     * Returns a copy of this specification with the given shape mask applied.
     */
    public IconSourceSpec withMaskSpec(IconMaskSpec newMaskSpec) {
        return new IconSourceSpec(sourcePath, cropBounds, newMaskSpec);
    }

    public Path sourcePath() {
        return sourcePath;
    }

    /**
     * Returns a defensive copy of the explicit square crop bounds, or {@code null} when
     * auto-centered cropping should be used.
     */
    public Rectangle cropBounds() {
        return cropBounds != null ? new Rectangle(cropBounds) : null;
    }

    public boolean isAutoCentered() {
        return cropBounds == null;
    }

    /**
     * Returns the silhouette mask specification applied when generating icon mipmaps.
     */
    public IconMaskSpec maskSpec() {
        return maskSpec;
    }
}
