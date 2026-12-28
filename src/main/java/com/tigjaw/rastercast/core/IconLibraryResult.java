package com.tigjaw.rastercast.core;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Immutable outcome of compiling one or more icon sources into a Windows {@code .dll} / {@code .icl}
 * resource-only icon library.
 */
public final class IconLibraryResult {

    private final Path outputPath;
    private final int iconCount;
    private final int totalFrameCount;
    private final boolean success;
    private final boolean cancelled;
    private final String message;
    private final List<ConversionResult> itemResults;
    private final Throwable cause;

    private IconLibraryResult(
            Path outputPath,
            int iconCount,
            int totalFrameCount,
            boolean success,
            boolean cancelled,
            String message,
            List<ConversionResult> itemResults,
            Throwable cause) {
        this.outputPath = outputPath;
        this.iconCount = iconCount;
        this.totalFrameCount = totalFrameCount;
        this.success = success;
        this.cancelled = cancelled;
        this.message = message == null ? "" : message;
        this.itemResults = List.copyOf(Objects.requireNonNull(itemResults, "itemResults must not be null"));
        this.cause = cause;
    }

    public static IconLibraryResult succeeded(
            Path outputPath,
            int iconCount,
            int totalFrameCount,
            List<ConversionResult> itemResults,
            String message) {
        Objects.requireNonNull(outputPath, "outputPath must not be null");
        return new IconLibraryResult(
                outputPath, iconCount, totalFrameCount, true, false, message, itemResults, null);
    }

    public static IconLibraryResult cancelled(
            Path outputPath,
            List<ConversionResult> itemResults,
            String message) {
        return new IconLibraryResult(
                outputPath, 0, 0, false, true, message, itemResults, null);
    }

    public static IconLibraryResult failed(
            Path outputPath,
            List<ConversionResult> itemResults,
            String message,
            Throwable cause) {
        return new IconLibraryResult(
                outputPath, 0, 0, false, false, message, itemResults, cause);
    }

    public Path outputPath() {
        return outputPath;
    }

    public int iconCount() {
        return iconCount;
    }

    public int totalFrameCount() {
        return totalFrameCount;
    }

    public boolean isSuccess() {
        return success;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public String message() {
        return message;
    }

    public List<ConversionResult> itemResults() {
        return itemResults;
    }

    public Throwable cause() {
        return cause;
    }
}
