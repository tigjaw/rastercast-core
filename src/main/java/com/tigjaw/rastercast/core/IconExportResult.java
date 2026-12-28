package com.tigjaw.rastercast.core;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Immutable aggregate outcome of exporting cropped icons as separate {@code .ico} files.
 */
public final class IconExportResult {

    private final List<ConversionResult> results;
    private final boolean cancelled;

    public IconExportResult(List<ConversionResult> results, boolean cancelled) {
        this.results = List.copyOf(Objects.requireNonNull(results, "results must not be null"));
        this.cancelled = cancelled;
    }

    public List<ConversionResult> results() {
        return results;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public int totalCount() {
        return results.size();
    }

    public int exportedCount() {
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

    public List<ConversionResult> failed() {
        return results.stream()
                .filter(r -> r.status() == ConversionStatus.FAILED)
                .collect(Collectors.toUnmodifiableList());
    }
}
