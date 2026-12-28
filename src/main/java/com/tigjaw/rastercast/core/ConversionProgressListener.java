package com.tigjaw.rastercast.core;

/**
 * Callback notified after each image in a batch conversion is processed.
 */
@FunctionalInterface
public interface ConversionProgressListener {

    /**
     * Called when a single file finishes processing (converted, skipped, failed, or cancelled).
     *
     * @param completedCount 1-based number of files processed so far
     * @param totalCount     total number of files in the batch
     * @param result         result for the file just processed
     */
    void onFileProcessed(int completedCount, int totalCount, ConversionResult result);
}
