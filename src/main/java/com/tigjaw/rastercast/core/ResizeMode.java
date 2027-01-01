package com.tigjaw.rastercast.core;

/**
 * Supported resize modes for batch image conversions.
 */
public enum ResizeMode {
    NONE("Original size",
            "Keep each image at its original pixel dimensions."),
    PERCENTAGE("Scale by (%)",
            "Scale width and height proportionally by a percentage (100% = unchanged, below 100% shrinks, above 100% enlarges)."),
    MAX_EDGE("Max edge (px)",
            "Limit the longest side (width for landscape, height for portrait) while preserving aspect ratio."),
    MAX_WIDTH("Max width (px)",
            "Limit image width to this pixel size and scale height proportionally."),
    MAX_HEIGHT("Max height (px)",
            "Limit image height to this pixel size and scale width proportionally."),
    FIT_WITHIN("Fit within (W \u00D7 H)",
            "Fit each image inside a maximum width \u00D7 height box without stretching or distorting.");

    private final String displayName;
    private final String description;

    ResizeMode(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    /**
     * Returns a user-friendly label for this resize mode.
     */
    public String displayName() {
        return displayName;
    }

    /**
     * Returns a concise tooltip-ready description of this resize mode.
     */
    public String description() {
        return description;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
