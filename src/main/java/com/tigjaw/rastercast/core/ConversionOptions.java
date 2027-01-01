package com.tigjaw.rastercast.core;

import java.awt.Color;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable configuration controlling single and batch image conversions.
 */
public final class ConversionOptions {

    public static final float DEFAULT_COMPRESSION_QUALITY = 0.90f;
    public static final float MIN_COMPRESSION_QUALITY = 0.10f;
    public static final float MAX_COMPRESSION_QUALITY = 1.00f;

    private final ImageFormat targetFormat;
    private final Path outputDirectory;
    private final boolean deleteOriginals;
    private final ConflictPolicy conflictPolicy;
    private final Color alphaBackground;
    private final IcoOversizePolicy icoOversizePolicy;
    private final ResizeSpec resizeSpec;
    private final float compressionQuality;
    private final boolean compressionQualityExplicit;

    private ConversionOptions(Builder builder) {
        this.targetFormat = builder.targetFormat;
        this.outputDirectory = builder.outputDirectory;
        this.deleteOriginals = builder.deleteOriginals;
        this.conflictPolicy = builder.conflictPolicy;
        this.alphaBackground = builder.alphaBackground;
        this.icoOversizePolicy = builder.icoOversizePolicy;
        this.resizeSpec = builder.resizeSpec;
        this.compressionQuality = builder.compressionQuality;
        this.compressionQualityExplicit = builder.compressionQualityExplicit;
    }

    /**
     * Creates a new builder initialized with safe defaults for the given target format.
     */
    public static Builder builder(ImageFormat targetFormat) {
        return new Builder(targetFormat);
    }

    public ImageFormat targetFormat() {
        return targetFormat;
    }

    /**
     * Optional destination directory. When {@code null}, converted files are written
     * alongside their corresponding source files.
     */
    public Path outputDirectory() {
        return outputDirectory;
    }

    public boolean deleteOriginals() {
        return deleteOriginals;
    }

    public ConflictPolicy conflictPolicy() {
        return conflictPolicy;
    }

    public Color alphaBackground() {
        return alphaBackground;
    }

    public IcoOversizePolicy icoOversizePolicy() {
        return icoOversizePolicy;
    }

    public ResizeSpec resizeSpec() {
        return resizeSpec;
    }

    public float compressionQuality() {
        return compressionQuality;
    }

    public boolean hasExplicitCompressionQuality() {
        return compressionQualityExplicit;
    }

    boolean hasExplicitLossyQuality() {
        return compressionQualityExplicit && targetFormat.supportsCompressionQuality();
    }

    public static final class Builder {
        private final ImageFormat targetFormat;
        private Path outputDirectory;
        private boolean deleteOriginals = false;
        private ConflictPolicy conflictPolicy = ConflictPolicy.RENAME_UNIQUE;
        private Color alphaBackground = Color.WHITE;
        private IcoOversizePolicy icoOversizePolicy = IcoOversizePolicy.SCALE_DOWN_TO_FIT;
        private ResizeSpec resizeSpec = ResizeSpec.none();
        private float compressionQuality = DEFAULT_COMPRESSION_QUALITY;
        private boolean compressionQualityExplicit = false;

        private Builder(ImageFormat targetFormat) {
            this.targetFormat = Objects.requireNonNull(targetFormat, "targetFormat must not be null");
        }

        public Builder outputDirectory(Path outputDirectory) {
            this.outputDirectory = outputDirectory;
            return this;
        }

        public Builder deleteOriginals(boolean deleteOriginals) {
            this.deleteOriginals = deleteOriginals;
            return this;
        }

        public Builder conflictPolicy(ConflictPolicy conflictPolicy) {
            this.conflictPolicy = Objects.requireNonNull(conflictPolicy, "conflictPolicy must not be null");
            return this;
        }

        public Builder alphaBackground(Color alphaBackground) {
            this.alphaBackground = Objects.requireNonNull(alphaBackground, "alphaBackground must not be null");
            return this;
        }

        public Builder icoOversizePolicy(IcoOversizePolicy icoOversizePolicy) {
            this.icoOversizePolicy = Objects.requireNonNull(icoOversizePolicy, "icoOversizePolicy must not be null");
            return this;
        }

        public Builder resizeSpec(ResizeSpec resizeSpec) {
            this.resizeSpec = Objects.requireNonNull(resizeSpec, "resizeSpec must not be null");
            return this;
        }

        public Builder compressionQuality(float compressionQuality) {
            if (!Float.isFinite(compressionQuality)
                    || compressionQuality < MIN_COMPRESSION_QUALITY
                    || compressionQuality > MAX_COMPRESSION_QUALITY) {
                throw new IllegalArgumentException(
                        "compressionQuality must be finite and between "
                                + MIN_COMPRESSION_QUALITY + " and " + MAX_COMPRESSION_QUALITY
                                + ", got " + compressionQuality);
            }
            this.compressionQuality = compressionQuality;
            this.compressionQualityExplicit = true;
            return this;
        }

        public ConversionOptions build() {
            return new ConversionOptions(this);
        }
    }
}
