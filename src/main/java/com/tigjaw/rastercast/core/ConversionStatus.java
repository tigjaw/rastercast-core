package com.tigjaw.rastercast.core;

/**
 * Outcome status for a single image conversion attempt.
 */
public enum ConversionStatus {
    CONVERTED,
    SKIPPED,
    FAILED,
    CANCELLED
}
