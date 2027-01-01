package com.tigjaw.rastercast.core;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable parsed handle to a Windows PE32 or PE32+ {@code .dll} / {@code .icl} icon library.
 * <p>
 * Instances hold <strong>zero</strong> open file handles; individual icon payloads are read on
 * demand via {@link #openReader()} or the convenience methods below.
 */
public final class IconLibrary {

    private final Path sourcePath;
    private final List<IconLibraryEntry> entries;
    private final int skippedGroupCount;
    private final boolean pe64;
    private final PeResourceReader.PeResourceIndex resourceIndex;

    IconLibrary(
            Path sourcePath,
            List<IconLibraryEntry> entries,
            int skippedGroupCount,
            boolean pe64,
            PeResourceReader.PeResourceIndex resourceIndex) {
        this.sourcePath = Objects.requireNonNull(sourcePath, "sourcePath must not be null");
        this.entries = List.copyOf(Objects.requireNonNull(entries, "entries must not be null"));
        this.skippedGroupCount = skippedGroupCount;
        this.pe64 = pe64;
        this.resourceIndex = Objects.requireNonNull(resourceIndex, "resourceIndex must not be null");
    }

    public Path sourcePath() {
        return sourcePath;
    }

    public List<IconLibraryEntry> entries() {
        return entries;
    }

    public int iconCount() {
        return entries.size();
    }

    public int skippedGroupCount() {
        return skippedGroupCount;
    }

    public boolean isPe64() {
        return pe64;
    }

    PeResourceReader.PeResourceIndex resourceIndex() {
        return resourceIndex;
    }

    /**
     * Looks up an entry by its {@link IconGroupId}.
     */
    public Optional<IconLibraryEntry> findEntry(IconGroupId groupId) {
        Objects.requireNonNull(groupId, "groupId must not be null");
        for (IconLibraryEntry entry : entries) {
            if (entry.groupId().equals(groupId)) {
                return Optional.of(entry);
            }
        }
        return Optional.empty();
    }

    /**
     * Opens a scoped {@link IconLibraryReader} backed by a single {@code FileChannel} for fast
     * sequential or batch extraction. Always close via try-with-resources.
     */
    public IconLibraryReader openReader() throws IOException {
        PeResourceReader.PeResourceIndex activeIndex =
                PeResourceReader.ensureFreshIndex(sourcePath, resourceIndex);
        return IconLibraryReader.open(sourcePath, activeIndex);
    }

    /**
     * Decodes the highest-ranked readable frame for {@code groupId}.
     */
    public BufferedImage readBestImage(IconGroupId groupId) throws IOException {
        Objects.requireNonNull(groupId, "groupId must not be null");
        try (IconLibraryReader reader = openReader()) {
            return reader.readBestImage(groupId);
        }
    }

    /**
     * Decodes all readable frames for {@code groupId}.
     */
    public List<BufferedImage> readAllFrames(IconGroupId groupId) throws IOException {
        Objects.requireNonNull(groupId, "groupId must not be null");
        try (IconLibraryReader reader = openReader()) {
            return reader.readAllFrames(groupId);
        }
    }

    /**
     * Extracts the raw frames for {@code groupId} into a standalone {@code .ico} byte array
     * without re-encoding image payloads.
     */
    public byte[] toIcoBytes(IconGroupId groupId) throws IOException {
        Objects.requireNonNull(groupId, "groupId must not be null");
        try (IconLibraryReader reader = openReader()) {
            return reader.toIcoBytes(groupId);
        }
    }

    List<IcoFrameEncoder.RawIconFrame> readRawFrames(IconGroupId groupId) throws IOException {
        Objects.requireNonNull(groupId, "groupId must not be null");
        try (IconLibraryReader reader = openReader()) {
            return reader.readRawFrames(groupId);
        }
    }
}
