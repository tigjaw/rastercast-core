package com.tigjaw.rastercast.core;

import java.util.List;
import java.util.Objects;

/**
 * Immutable summary of a single icon group ({@code RT_GROUP_ICON}) discovered inside a Windows
 * PE {@code .dll} / {@code .icl} icon library.
 */
public final class IconLibraryEntry {

    private final int index;
    private final IconGroupId groupId;
    private final int bestWidth;
    private final int bestHeight;
    private final int bestBitCount;
    private final List<IconLibraryFrameInfo> frames;
    private final int skippedFrameCount;

    /**
     * Creates an immutable library entry record.
     */
    public IconLibraryEntry(
            int index,
            IconGroupId groupId,
            int bestWidth,
            int bestHeight,
            int bestBitCount,
            List<IconLibraryFrameInfo> frames,
            int skippedFrameCount) {
        if (index < 0) {
            throw new IllegalArgumentException("index must be non-negative: " + index);
        }
        this.groupId = Objects.requireNonNull(groupId, "groupId must not be null");
        this.frames = List.copyOf(Objects.requireNonNull(frames, "frames must not be null"));
        if (this.frames.isEmpty()) {
            throw new IllegalArgumentException("frames must not be empty for group " + groupId);
        }
        if (skippedFrameCount < 0) {
            throw new IllegalArgumentException("skippedFrameCount must be non-negative: " + skippedFrameCount);
        }
        this.index = index;
        this.bestWidth = bestWidth;
        this.bestHeight = bestHeight;
        this.bestBitCount = bestBitCount;
        this.skippedFrameCount = skippedFrameCount;
    }

    /**
     * Returns the 0-based order index of this entry within the parsed library.
     */
    public int index() {
        return index;
    }

    public IconGroupId groupId() {
        return groupId;
    }

    public int frameCount() {
        return frames.size();
    }

    public int bestWidth() {
        return bestWidth;
    }

    public int bestHeight() {
        return bestHeight;
    }

    public int bestBitCount() {
        return bestBitCount;
    }

    /**
     * Returns an unmodifiable list of valid frames in this group.
     */
    public List<IconLibraryFrameInfo> frames() {
        return frames;
    }

    /**
     * Returns the number of invalid/dangling/oversized frames skipped when indexing this group.
     */
    public int skippedFrameCount() {
        return skippedFrameCount;
    }

    /**
     * Returns a Windows-safe output filename stem combining the library stem and this group ID
     * (e.g. {@code "shell32_id1"} or {@code "app_MAINICON"}).
     */
    public String suggestedBaseName(String libraryStem) {
        return IconGroupId.sanitizeFileNameToken(libraryStem) + "_" + groupId.fileNameToken();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof IconLibraryEntry)) {
            return false;
        }
        IconLibraryEntry that = (IconLibraryEntry) o;
        return index == that.index
                && bestWidth == that.bestWidth
                && bestHeight == that.bestHeight
                && bestBitCount == that.bestBitCount
                && skippedFrameCount == that.skippedFrameCount
                && groupId.equals(that.groupId)
                && frames.equals(that.frames);
    }

    @Override
    public int hashCode() {
        return Objects.hash(index, groupId, bestWidth, bestHeight, bestBitCount, frames, skippedFrameCount);
    }

    @Override
    public String toString() {
        return "IconLibraryEntry[index=" + index
                + ", groupId=" + groupId
                + ", frames=" + frames.size()
                + ", best=" + bestWidth + "x" + bestHeight + "@" + bestBitCount + "bpp"
                + ", skipped=" + skippedFrameCount + "]";
    }
}
