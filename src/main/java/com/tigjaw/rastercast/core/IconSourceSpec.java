package com.tigjaw.rastercast.core;

import java.awt.Rectangle;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable input specification for an icon generated from either a source raster image file
 * or an icon group inside an existing Windows PE {@code .dll} / {@code .icl} icon library.
 * <p>
 * When {@link #cropBounds()} is {@code null}, RasterCast automatically crops the largest
 * centered square from the source image (or performs lossless passthrough for uncropped,
 * unmasked library icons).
 */
public final class IconSourceSpec {

    private final Path sourcePath;
    private final Rectangle cropBounds;
    private final IconMaskSpec maskSpec;
    private final IconGroupId libraryGroupId;
    private final String outputBaseName;

    private IconSourceSpec(
            Path sourcePath,
            Rectangle cropBounds,
            IconMaskSpec maskSpec,
            IconGroupId libraryGroupId,
            String outputBaseName) {
        this.sourcePath = Objects.requireNonNull(sourcePath, "sourcePath must not be null");
        this.cropBounds = cropBounds != null ? new Rectangle(cropBounds) : null;
        this.maskSpec = Objects.requireNonNull(maskSpec, "maskSpec must not be null");
        this.libraryGroupId = libraryGroupId;
        this.outputBaseName = (outputBaseName != null && !outputBaseName.isBlank()) ? outputBaseName : null;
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
        return new IconSourceSpec(sourcePath, null, maskSpec, null, null);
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
        validateCropBounds(cropBounds);
        return new IconSourceSpec(sourcePath, cropBounds, maskSpec, null, null);
    }

    /**
     * Creates a specification referencing an icon group inside an existing {@code .dll} /
     * {@code .icl} library with lossless passthrough (no crop, no mask).
     */
    public static IconSourceSpec fromLibrary(Path libraryPath, IconGroupId groupId) {
        return fromLibrary(libraryPath, groupId, null, null, IconMaskSpec.none());
    }

    /**
     * Creates a specification referencing an icon group inside an existing {@code .dll} /
     * {@code .icl} library with the given shape mask.
     */
    public static IconSourceSpec fromLibrary(Path libraryPath, IconGroupId groupId, IconMaskSpec maskSpec) {
        return fromLibrary(libraryPath, groupId, null, null, maskSpec);
    }

    /**
     * Creates a specification referencing an icon group inside an existing {@code .dll} /
     * {@code .icl} library with optional output base name, optional explicit crop bounds, and
     * optional shape mask.
     */
    public static IconSourceSpec fromLibrary(
            Path libraryPath,
            IconGroupId groupId,
            String outputBaseName,
            Rectangle cropBounds,
            IconMaskSpec maskSpec) {
        Objects.requireNonNull(groupId, "groupId must not be null");
        if (cropBounds != null) {
            validateCropBounds(cropBounds);
        }
        String sanitizedBaseName = null;
        if (outputBaseName != null && !outputBaseName.isBlank()) {
            sanitizedBaseName = IconGroupId.sanitizeFileNameToken(outputBaseName);
        } else {
            String libStem = ImageFormat.extractBaseName(Objects.requireNonNull(libraryPath, "libraryPath must not be null"));
            sanitizedBaseName = IconGroupId.sanitizeFileNameToken(libStem) + "_" + groupId.fileNameToken();
        }
        return new IconSourceSpec(
                libraryPath,
                cropBounds,
                maskSpec != null ? maskSpec : IconMaskSpec.none(),
                groupId,
                sanitizedBaseName);
    }

    private static void validateCropBounds(Rectangle cropBounds) {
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
    }

    /**
     * Returns a copy of this specification with the given shape mask applied, preserving
     * any library group ID and output base name.
     */
    public IconSourceSpec withMaskSpec(IconMaskSpec newMaskSpec) {
        return new IconSourceSpec(sourcePath, cropBounds, newMaskSpec, libraryGroupId, outputBaseName);
    }

    public Path sourcePath() {
        return sourcePath;
    }

    /**
     * Returns a defensive copy of the explicit square crop bounds, or {@code null} when
     * auto-centered cropping (or lossless library passthrough) should be used.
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

    /**
     * Returns {@code true} if this specification references an icon group inside a
     * {@code .dll} / {@code .icl} library rather than a standalone raster image file.
     */
    public boolean isLibrarySource() {
        return libraryGroupId != null;
    }

    /**
     * Returns the referenced {@code RT_GROUP_ICON} identifier for library sources, or
     * {@code null} for standalone image file sources.
     */
    public IconGroupId libraryGroupId() {
        return libraryGroupId;
    }

    /**
     * Returns the explicit output filename stem (without extension), or {@code null} when
     * the stem should be derived from {@link #sourcePath()}.
     */
    public String outputBaseName() {
        return outputBaseName;
    }

    /**
     * Returns {@link #outputBaseName()} if present, otherwise {@link ImageFormat#extractBaseName(Path)}.
     */
    public String resolvedOutputBaseName() {
        if (outputBaseName != null && !outputBaseName.isBlank()) {
            return outputBaseName;
        }
        return ImageFormat.extractBaseName(sourcePath);
    }
}
