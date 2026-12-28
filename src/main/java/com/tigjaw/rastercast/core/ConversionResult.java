package com.tigjaw.rastercast.core;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Immutable outcome of converting a single image file.
 */
public final class ConversionResult {

    private final Path sourcePath;
    private final Path outputPath;
    private final ImageFormat sourceFormat;
    private final ImageFormat targetFormat;
    private final ConversionStatus status;
    private final boolean originalDeleted;
    private final String message;
    private final Throwable cause;

    private ConversionResult(
            Path sourcePath,
            Path outputPath,
            ImageFormat sourceFormat,
            ImageFormat targetFormat,
            ConversionStatus status,
            boolean originalDeleted,
            String message,
            Throwable cause) {
        this.sourcePath = Objects.requireNonNull(sourcePath, "sourcePath must not be null");
        this.outputPath = outputPath;
        this.sourceFormat = sourceFormat;
        this.targetFormat = Objects.requireNonNull(targetFormat, "targetFormat must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.originalDeleted = originalDeleted;
        this.message = message == null ? "" : message;
        this.cause = cause;
    }

    public static ConversionResult converted(
            Path sourcePath,
            Path outputPath,
            ImageFormat sourceFormat,
            ImageFormat targetFormat,
            boolean originalDeleted,
            String message) {
        Objects.requireNonNull(outputPath, "outputPath must not be null for CONVERTED status");
        return new ConversionResult(
                sourcePath,
                outputPath,
                sourceFormat,
                targetFormat,
                ConversionStatus.CONVERTED,
                originalDeleted,
                message,
                null);
    }

    public static ConversionResult skipped(
            Path sourcePath,
            Path outputPath,
            ImageFormat sourceFormat,
            ImageFormat targetFormat,
            String message) {
        return new ConversionResult(
                sourcePath,
                outputPath,
                sourceFormat,
                targetFormat,
                ConversionStatus.SKIPPED,
                false,
                message,
                null);
    }

    public static ConversionResult failed(
            Path sourcePath,
            ImageFormat sourceFormat,
            ImageFormat targetFormat,
            String message,
            Throwable cause) {
        return new ConversionResult(
                sourcePath,
                null,
                sourceFormat,
                targetFormat,
                ConversionStatus.FAILED,
                false,
                message,
                cause);
    }

    public static ConversionResult cancelled(
            Path sourcePath,
            ImageFormat sourceFormat,
            ImageFormat targetFormat) {
        return new ConversionResult(
                sourcePath,
                null,
                sourceFormat,
                targetFormat,
                ConversionStatus.CANCELLED,
                false,
                "Cancelled before processing",
                null);
    }

    public Path sourcePath() {
        return sourcePath;
    }

    public Path outputPath() {
        return outputPath;
    }

    public ImageFormat sourceFormat() {
        return sourceFormat;
    }

    public ImageFormat targetFormat() {
        return targetFormat;
    }

    public ConversionStatus status() {
        return status;
    }

    public boolean originalDeleted() {
        return originalDeleted;
    }

    public String message() {
        return message;
    }

    public Throwable cause() {
        return cause;
    }

    public boolean isSuccess() {
        return status == ConversionStatus.CONVERTED;
    }
}
