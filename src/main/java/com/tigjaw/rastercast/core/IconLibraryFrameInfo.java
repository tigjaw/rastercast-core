package com.tigjaw.rastercast.core;

import java.util.Objects;

/**
 * Immutable metadata describing a single {@code RT_ICON} frame referenced by an
 * {@code RT_GROUP_ICON} resource entry inside a Windows PE {@code .dll} / {@code .icl} library.
 */
public final class IconLibraryFrameInfo {

    private final int width;
    private final int height;
    private final int bitCount;
    private final int bytesInRes;
    private final int rtIconId;

    /**
     * Creates frame metadata for a single icon image within a group.
     */
    public IconLibraryFrameInfo(int width, int height, int bitCount, int bytesInRes, int rtIconId) {
        this.width = width;
        this.height = height;
        this.bitCount = bitCount;
        this.bytesInRes = bytesInRes;
        this.rtIconId = rtIconId;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int bitCount() {
        return bitCount;
    }

    public int bytesInRes() {
        return bytesInRes;
    }

    public int rtIconId() {
        return rtIconId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof IconLibraryFrameInfo)) {
            return false;
        }
        IconLibraryFrameInfo that = (IconLibraryFrameInfo) o;
        return width == that.width
                && height == that.height
                && bitCount == that.bitCount
                && bytesInRes == that.bytesInRes
                && rtIconId == that.rtIconId;
    }

    @Override
    public int hashCode() {
        return Objects.hash(width, height, bitCount, bytesInRes, rtIconId);
    }

    @Override
    public String toString() {
        return "IconLibraryFrameInfo[" + width + "x" + height
                + ", " + bitCount + "bpp"
                + ", bytes=" + bytesInRes
                + ", rtIconId=" + rtIconId + "]";
    }
}
