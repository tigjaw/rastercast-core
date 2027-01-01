package com.tigjaw.rastercast.core;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Scoped single-{@link FileChannel} reader for fast batch decoding and lossless extraction from
 * a Windows PE {@code .dll} / {@code .icl} icon library.
 * <p>
 * Always close instances with try-with-resources before attempting to overwrite the source file.
 */
public final class IconLibraryReader implements AutoCloseable {

    private final Path sourcePath;
    private final PeResourceReader.PeResourceIndex index;
    private final FileChannel channel;
    private boolean closed;

    private IconLibraryReader(
            Path sourcePath,
            PeResourceReader.PeResourceIndex index,
            FileChannel channel) {
        this.sourcePath = sourcePath;
        this.index = index;
        this.channel = channel;
    }

    static IconLibraryReader open(Path sourcePath, PeResourceReader.PeResourceIndex index) throws IOException {
        Objects.requireNonNull(sourcePath, "sourcePath must not be null");
        Objects.requireNonNull(index, "index must not be null");
        FileChannel channel = FileChannel.open(sourcePath, StandardOpenOption.READ);
        return new IconLibraryReader(sourcePath, index, channel);
    }

    /**
     * Decodes the highest-ranked readable frame for {@code groupId}, falling back to lower-ranked
     * frames in the same group if the preferred frame fails to decode.
     */
    public BufferedImage readBestImage(IconGroupId groupId) throws IOException {
        ensureOpen();
        PeResourceReader.IndexedGroup group = requireGroup(groupId);
        List<PeResourceReader.IndexedFrame> ranked = PeResourceReader.rankFrames(group.frames());
        IOException lastError = null;
        for (PeResourceReader.IndexedFrame frame : ranked) {
            try {
                byte[] payload = readExact(frame.fileOffset(), frame.size());
                int entryHeight = frame.height() > 0 ? frame.height() : 256;
                return IcoFrameDecoder.decodeSingleFrame(payload, entryHeight);
            } catch (IOException ex) {
                lastError = ex;
            }
        }
        throw new IOException(
                "No readable icon frame found for group " + groupId.displayLabel()
                        + " in " + fileNameOf(sourcePath),
                lastError);
    }

    /**
     * Decodes all readable frames belonging to {@code groupId}.
     *
     * @throws IOException if zero frames in the group can be decoded
     */
    public List<BufferedImage> readAllFrames(IconGroupId groupId) throws IOException {
        ensureOpen();
        PeResourceReader.IndexedGroup group = requireGroup(groupId);
        List<BufferedImage> decoded = new ArrayList<>(group.frames().size());
        IOException lastError = null;
        for (PeResourceReader.IndexedFrame frame : group.frames()) {
            try {
                byte[] payload = readExact(frame.fileOffset(), frame.size());
                int entryHeight = frame.height() > 0 ? frame.height() : 256;
                decoded.add(IcoFrameDecoder.decodeSingleFrame(payload, entryHeight));
            } catch (IOException ex) {
                lastError = ex;
            }
        }
        if (decoded.isEmpty()) {
            throw new IOException(
                    "No readable icon frame found for group " + groupId.displayLabel()
                            + " in " + fileNameOf(sourcePath),
                    lastError);
        }
        return List.copyOf(decoded);
    }

    /**
     * Assembles all raw {@code RT_ICON} payloads of {@code groupId} into a standalone {@code .ico}
     * byte array without re-encoding image data.
     */
    public byte[] toIcoBytes(IconGroupId groupId) throws IOException {
        List<IcoFrameEncoder.RawIconFrame> rawFrames = readRawFrames(groupId);
        return IcoFrameEncoder.assembleRawIcoFile(rawFrames);
    }

    List<IcoFrameEncoder.RawIconFrame> readRawFrames(IconGroupId groupId) throws IOException {
        ensureOpen();
        PeResourceReader.IndexedGroup group = requireGroup(groupId);
        List<IcoFrameEncoder.RawIconFrame> rawFrames = new ArrayList<>(group.frames().size());
        for (PeResourceReader.IndexedFrame frame : group.frames()) {
            byte[] payload = readExact(frame.fileOffset(), frame.size());
            rawFrames.add(new IcoFrameEncoder.RawIconFrame(
                    frame.rawWidthByte(),
                    frame.rawHeightByte(),
                    frame.colorCountByte(),
                    frame.reservedByte(),
                    frame.planes(),
                    frame.bitCount(),
                    payload));
        }
        if (rawFrames.isEmpty()) {
            throw new IOException(
                    "Icon group " + groupId.displayLabel() + " has no frames in " + fileNameOf(sourcePath));
        }
        return List.copyOf(rawFrames);
    }

    private PeResourceReader.IndexedGroup requireGroup(IconGroupId groupId) throws IOException {
        Objects.requireNonNull(groupId, "groupId must not be null");
        PeResourceReader.IndexedGroup group = index.findGroup(groupId);
        if (group == null) {
            throw new IOException(
                    "Icon group " + groupId.displayLabel() + " not found in " + fileNameOf(sourcePath));
        }
        return group;
    }

    private byte[] readExact(long fileOffset, int length) throws IOException {
        if (length <= 0 || length > PeResourceReader.MAX_FRAME_BYTES) {
            throw new IOException("Invalid RT_ICON frame length: " + length);
        }
        long fileSize = channel.size();
        if (fileOffset < 0L || fileOffset + length > fileSize) {
            throw new IOException(
                    "RT_ICON payload range [" + fileOffset + ", " + (fileOffset + length)
                            + ") exceeds file length " + fileSize);
        }
        byte[] data = new byte[length];
        ByteBuffer buffer = ByteBuffer.wrap(data);
        long pos = fileOffset;
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, pos);
            if (read < 0) {
                throw new IOException(
                        "Unexpected EOF while reading RT_ICON payload at offset " + pos
                                + " in " + fileNameOf(sourcePath));
            }
            pos += read;
        }
        return data;
    }

    private void ensureOpen() throws IOException {
        if (closed || !channel.isOpen()) {
            throw new IOException("IconLibraryReader is closed for " + fileNameOf(sourcePath));
        }
    }

    private static String fileNameOf(Path path) {
        Path name = path.getFileName();
        return name != null ? name.toString() : path.toString();
    }

    @Override
    public void close() throws IOException {
        if (!closed) {
            closed = true;
            channel.close();
        }
    }
}
