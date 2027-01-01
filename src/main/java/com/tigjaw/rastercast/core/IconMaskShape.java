package com.tigjaw.rastercast.core;

/**
 * Supported silhouette mask shapes for exported icons.
 */
public enum IconMaskShape {
    NONE("Square",
            "Keep the full square icon with no shape mask."),
    ROUNDED_RECT("Rounded",
            "Round the icon corners using the adjustable Corner Radius slider."),
    SQUIRCLE("Squircle",
            "Apply a smooth Windows 11 / macOS-style continuous squircle mask."),
    CIRCLE("Circle",
            "Mask the icon into a clean anti-aliased circle.");

    private final String displayName;
    private final String description;

    IconMaskShape(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    /**
     * Returns a user-friendly label for this icon mask shape.
     */
    public String displayName() {
        return displayName;
    }

    /**
     * Returns a concise tooltip-ready description of this mask shape.
     */
    public String description() {
        return description;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
