package com.tigjaw.rastercast.core;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Immutable aggregate outcome of a batch conversion run.
 */
public final class BatchConversionResult {

    private final List<ConversionResult> results;
    private final ImageFormat targetFormat;
    private final boolean deleteOriginalsRequested;
    private final boolean cancelled;

    public BatchConversionResult(
            List<ConversionResult> results,
            ImageFormat targetFormat,
            boolean deleteOriginalsRequested,
            boolean cancelled) {
        this.results = List.copyOf(Objects.requireNonNull(results, "results must not be null"));
        this.targetFormat = Objects.requireNonNull(targetFormat, "targetFormat must not be null");
        this.deleteOriginalsRequested = deleteOriginalsRequested;
        this.cancelled = cancelled;
    }

    public List<ConversionResult> results() {
        return results;
    }

    public ImageFormat targetFormat() {
        return targetFormat;
    }

    public boolean deleteOriginalsRequested() {
        return deleteOriginalsRequested;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public int totalCount() {
        return results.size();
    }

    public int convertedCount() {
        return (int) results.stream().filter(r -> r.status() == ConversionStatus.CONVERTED).count();
    }

    public int skippedCount() {
        return (int) results.stream().filter(r -> r.status() == ConversionStatus.SKIPPED).count();
    }

    public int failedCount() {
        return (int) results.stream().filter(r -> r.status() == ConversionStatus.FAILED).count();
    }

    public int cancelledCount() {
        return (int) results.stream().filter(r -> r.status() == ConversionStatus.CANCELLED).count();
    }

    public int deletedCount() {
        return (int) results.stream().filter(ConversionResult::originalDeleted).count();
    }

    public List<ConversionResult> converted() {
        return results.stream()
                .filter(r -> r.status() == ConversionStatus.CONVERTED)
                .collect(Collectors.toUnmodifiableList());
    }

    public List<ConversionResult> skipped() {
        return results.stream()
                .filter(r -> r.status() == ConversionStatus.SKIPPED)
                .collect(Collectors.toUnmodifiableList());
    }

    public List<ConversionResult> failed() {
        return results.stream()
                .filter(r -> r.status() == ConversionStatus.FAILED)
                .collect(Collectors.toUnmodifiableList());
    }
}
