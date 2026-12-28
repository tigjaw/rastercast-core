package com.tigjaw.rastercast.core;

/**
 * Defines how RasterCast resolves output file name collisions when the target path
 * already exists and is a different file from the input.
 */
public enum ConflictPolicy {
    /**
     * Generate a unique sibling file name such as {@code photo (1).png}.
     */
    RENAME_UNIQUE,

    /**
     * Replace the existing output file atomically.
     */
    OVERWRITE,

    /**
     * Skip conversion without modifying the existing output file.
     */
    SKIP
}
