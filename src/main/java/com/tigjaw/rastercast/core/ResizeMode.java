package com.tigjaw.rastercast.core;

/**
 * Supported resize modes for batch image conversions.
 */
public enum ResizeMode {
    NONE("Original size"),
    FIT_WITHIN("Fit within (px)"),
    PERCENTAGE("Scale by (%)");

    private final String displayName;

    ResizeMode(String displayName) {
        this.displayName = displayName;
    }

    /**
     * Returns a user-friendly label for this resize mode.
     */
    public String displayName() {
        return displayName;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
