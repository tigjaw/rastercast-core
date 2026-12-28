package com.tigjaw.rastercast.core;

/**
 * Defines how images larger than the maximum ICO dimension (256x256) are handled
 * when converting to {@link ImageFormat#ICO}.
 */
public enum IcoOversizePolicy {
    /**
     * Proportionally scale down images larger than 256x256 so both dimensions fit within 256px.
     */
    SCALE_DOWN_TO_FIT,

    /**
     * Reject images larger than 256x256 with a failure result.
     */
    REJECT
}
