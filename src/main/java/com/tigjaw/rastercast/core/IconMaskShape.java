package com.tigjaw.rastercast.core;

/**
 * Supported silhouette mask shapes for exported icons.
 */
public enum IconMaskShape {
    NONE("Square"),
    ROUNDED_RECT("Rounded"),
    SQUIRCLE("Squircle"),
    CIRCLE("Circle");

    private final String displayName;

    IconMaskShape(String displayName) {
        this.displayName = displayName;
    }

    /**
     * Returns a user-friendly label for this icon mask shape.
     */
    public String displayName() {
        return displayName;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
