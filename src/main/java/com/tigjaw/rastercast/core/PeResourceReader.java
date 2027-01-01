package com.tigjaw.rastercast.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Package-private, pure-Java reader for Windows PE32 and PE32+ (64-bit) {@code .dll} / {@code .icl}
 * icon resource libraries ({@code RT_ICON} = 3, {@code RT_GROUP_ICON} = 14).
 * <p>
 * Streams only headers, resource directory tables, and {@code GRPICONDIR} entries via a single
 * {@link FileChannel} without loading the entire PE binary into memory.
 */
final class PeResourceReader {

    static final int RT_ICON = 3;
    static final int RT_GROUP_ICON = 14;
    static final int LANG_EN_US = 0x0409;
    static final int LANG_NEUTRAL = 0x0000;

    static final long MAX_PE_FILE_BYTES = 128L * 1024L * 1024L;
    static final int MAX_SECTIONS = 96;
    static final int MAX_DIRECTORY_DEPTH = 3;
    static final int MAX_DIR_ENTRIES = 65_536;
    static final int MAX_TOTAL_GROUPS = 10_000;
    static final int MAX_TOTAL_RT_ICONS = 65_535;
    static final int MAX_GROUP_FRAMES = 256;
    static final int MAX_NAME_CHARS = 256;
    static final int MAX_FRAME_BYTES = 16 * 1024 * 1024;

    private static final int DOS_MAGIC_MZ = 0x5A4D;
    private static final int PE32_MAGIC = 0x010B;
    private static final int PE32_PLUS_MAGIC = 0x020B;
    private static final int MIN_LFANEW = 0x40;
    private static final int COFF_HEADER_SIZE = 20;
    private static final int SECTION_HEADER_SIZE = 40;
    private static final int DIR_HEADER_SIZE = 16;
    private static final int DIR_ENTRY_SIZE = 8;
    private static final int DATA_ENTRY_SIZE = 16;
    private static final long SUBDIR_FLAG = 0x8000_0000L;
    private static final long NAME_FLAG = 0x8000_0000L;
    private static final long OFFSET_MASK = 0x7FFF_FFFFL;

    private static final int GRPICONDIR_SIZE = 6;
    private static final int GRPICONDIRENTRY_SIZE = 14;

    private static final String UNSUPPORTED_PE_MSG =
            "Unsupported 16-bit or non-PE file; RasterCast supports 32-bit and 64-bit Windows PE .dll/.icl libraries.";

    private PeResourceReader() {
    }

    static IconLibrary readLibrary(Path libraryPath) throws IOException {
        Objects.requireNonNull(libraryPath, "libraryPath must not be null");
        if (!Files.exists(libraryPath)) {
            throw new IOException("Icon library file does not exist: " + libraryPath);
        }
        if (!Files.isRegularFile(libraryPath)) {
            throw new IOException("Icon library path is not a regular file: " + libraryPath);
        }
        if (!Files.isReadable(libraryPath)) {
            throw new IOException("Icon library file is not readable: " + libraryPath);
        }

        long fileSize = Files.size(libraryPath);
        if (fileSize > MAX_PE_FILE_BYTES) {
            throw new IOException(
                    "Icon library exceeds maximum supported size of "
                            + (MAX_PE_FILE_BYTES / (1024L * 1024L)) + " MB (" + fileSize + " bytes): "
                            + fileNameOf(libraryPath));
        }
        if (fileSize < MIN_LFANEW) {
            throw new IOException(UNSUPPORTED_PE_MSG);
        }
        long lastModifiedMillis = Files.getLastModifiedTime(libraryPath).toMillis();

        PeResourceIndex index;
        try (FileChannel channel = FileChannel.open(libraryPath, StandardOpenOption.READ)) {
            index = parseChannel(channel, libraryPath, fileSize, lastModifiedMillis);
        }

        return new IconLibrary(
                libraryPath,
                index.entries(),
                index.skippedGroupCount(),
                index.isPe64(),
                index);
    }

    static PeResourceIndex ensureFreshIndex(Path libraryPath, PeResourceIndex existing) throws IOException {
        if (!Files.exists(libraryPath) || !Files.isRegularFile(libraryPath)) {
            throw new IOException("Icon library file is no longer accessible: " + libraryPath);
        }
        long currentSize = Files.size(libraryPath);
        long currentMtime = Files.getLastModifiedTime(libraryPath).toMillis();
        if (currentSize == existing.indexedFileSize() && currentMtime == existing.indexedLastModifiedMillis()) {
            return existing;
        }
        if (currentSize > MAX_PE_FILE_BYTES) {
            throw new IOException(
                    "Icon library exceeds maximum supported size of "
                            + (MAX_PE_FILE_BYTES / (1024L * 1024L)) + " MB: " + fileNameOf(libraryPath));
        }
        try (FileChannel channel = FileChannel.open(libraryPath, StandardOpenOption.READ)) {
            return parseChannel(channel, libraryPath, currentSize, currentMtime);
        }
    }

    static List<IndexedFrame> rankFrames(List<IndexedFrame> frames) {
        List<IndexedFrame> sorted = new ArrayList<>(frames);
        sorted.sort(Comparator
                .comparingLong((IndexedFrame f) -> (long) f.width() * f.height()).reversed()
                .thenComparing(Comparator.comparingInt(IndexedFrame::effectiveBitCount).reversed())
                .thenComparing(Comparator.comparingInt(IndexedFrame::size).reversed()));
        return sorted;
    }

    private static PeResourceIndex parseChannel(
            FileChannel channel,
            Path libraryPath,
            long fileSize,
            long lastModifiedMillis) throws IOException {
        String fileName = fileNameOf(libraryPath);

        // 1. DOS Header
        byte[] dosHeader = readFully(channel, fileSize, 0L, MIN_LFANEW);
        int mzMagic = readU16LE(dosHeader, 0);
        if (mzMagic != DOS_MAGIC_MZ) {
            throw new IOException(UNSUPPORTED_PE_MSG);
        }
        long peOffset = readU32LE(dosHeader, 0x3C);
        if (peOffset < MIN_LFANEW || peOffset + 4L + COFF_HEADER_SIZE > fileSize) {
            throw new IOException(UNSUPPORTED_PE_MSG);
        }

        // 2. PE Signature
        byte[] peSig = readFully(channel, fileSize, peOffset, 4);
        if (peSig[0] != 'P' || peSig[1] != 'E' || peSig[2] != 0 || peSig[3] != 0) {
            throw new IOException(UNSUPPORTED_PE_MSG);
        }

        // 3. COFF File Header
        long coffOffset = peOffset + 4L;
        byte[] coff = readFully(channel, fileSize, coffOffset, COFF_HEADER_SIZE);
        int numberOfSections = readU16LE(coff, 2);
        int sizeOfOptionalHeader = readU16LE(coff, 16);
        if (numberOfSections < 1 || numberOfSections > MAX_SECTIONS) {
            throw new IOException(
                    "Invalid PE section count (" + numberOfSections + ") in " + fileName);
        }

        long optOffset = coffOffset + COFF_HEADER_SIZE;
        if (sizeOfOptionalHeader < 2 || optOffset + sizeOfOptionalHeader > fileSize) {
            throw new IOException("Truncated PE optional header in " + fileName);
        }

        // 4. Optional Header (PE32 vs PE32+)
        byte[] opt = readFully(channel, fileSize, optOffset, sizeOfOptionalHeader);
        int optMagic = readU16LE(opt, 0);
        final boolean pe64;
        final int numRvaRelOffset;
        final int dataDirRelOffset;
        if (optMagic == PE32_MAGIC) {
            pe64 = false;
            numRvaRelOffset = 92;
            dataDirRelOffset = 96;
        } else if (optMagic == PE32_PLUS_MAGIC) {
            pe64 = true;
            numRvaRelOffset = 108;
            dataDirRelOffset = 112;
        } else {
            throw new IOException(
                    "Unsupported PE optional header magic 0x"
                            + Integer.toHexString(optMagic).toUpperCase() + " in " + fileName);
        }

        if (sizeOfOptionalHeader < dataDirRelOffset + 24) {
            throw new IOException("No icon resources found in " + fileName);
        }
        long numberOfRvaAndSizes = readU32LE(opt, numRvaRelOffset);
        if (numberOfRvaAndSizes < 3L) {
            throw new IOException("No icon resources found in " + fileName);
        }

        long resourceRva = readU32LE(opt, dataDirRelOffset + 16);
        long resourceSize = readU32LE(opt, dataDirRelOffset + 20);
        if (resourceRva == 0L || resourceSize == 0L) {
            throw new IOException("No icon resources found in " + fileName);
        }

        // 5. Section Table
        long sectionTableOffset = optOffset + sizeOfOptionalHeader;
        long sectionTableBytes = (long) numberOfSections * SECTION_HEADER_SIZE;
        if (sectionTableOffset + sectionTableBytes > fileSize) {
            throw new IOException("Truncated PE section table in " + fileName);
        }
        byte[] sectionBytes = readFully(channel, fileSize, sectionTableOffset, (int) sectionTableBytes);
        List<Section> sections = new ArrayList<>(numberOfSections);
        for (int i = 0; i < numberOfSections; i++) {
            int off = i * SECTION_HEADER_SIZE;
            long virtualSize = readU32LE(sectionBytes, off + 8);
            long virtualAddress = readU32LE(sectionBytes, off + 12);
            long sizeOfRawData = readU32LE(sectionBytes, off + 16);
            long pointerToRawData = readU32LE(sectionBytes, off + 20);
            sections.add(new Section(virtualSize, virtualAddress, sizeOfRawData, pointerToRawData));
        }

        SectionMapper mapper = new SectionMapper(sections, fileSize, resourceRva);
        long rootDirFileOffset = mapper.rvaToFileOffset(resourceRva, DIR_HEADER_SIZE);
        if (rootDirFileOffset < 0L) {
            throw new IOException("Invalid resource directory RVA in " + fileName);
        }

        // 6. Resource directory traversal (Level 1 -> Level 2 -> Level 3)
        TraversalState state = new TraversalState();
        List<DirEntry> level1Entries = readDirectoryEntries(channel, fileSize, rootDirFileOffset, 1, state);

        Long rtIconDirRel = null;
        Long rtGroupDirRel = null;
        for (DirEntry entry : level1Entries) {
            if (!entry.isSubdirectory() || entry.isNamed()) {
                continue;
            }
            if (entry.idOrNameOffset() == RT_ICON && rtIconDirRel == null) {
                rtIconDirRel = entry.dataOrSubdirOffset();
            } else if (entry.idOrNameOffset() == RT_GROUP_ICON && rtGroupDirRel == null) {
                rtGroupDirRel = entry.dataOrSubdirOffset();
            }
        }

        if (rtGroupDirRel == null || rtIconDirRel == null) {
            throw new IOException(noIconResourcesMessage(fileName));
        }

        // Collect RT_ICON leaves (ID 1..65535 -> ResourceSlice)
        Map<Integer, ResourceSlice> rtIconSlices = new HashMap<>();
        long rtIconDirFileOff = mapper.resourceRelToFileOffset(rtIconDirRel, DIR_HEADER_SIZE);
        if (rtIconDirFileOff >= 0L) {
            state.visitedStack.add(rootDirFileOffset);
            try {
                if (state.visitedStack.add(rtIconDirFileOff)) {
                    try {
                        List<DirEntry> iconEntries = readDirectoryEntries(
                                channel, fileSize, rtIconDirFileOff, 2, state);
                        for (DirEntry entry : iconEntries) {
                            if (rtIconSlices.size() >= MAX_TOTAL_RT_ICONS) {
                                break;
                            }
                            if (entry.isNamed() || !entry.isSubdirectory()) {
                                continue;
                            }
                            int id = (int) entry.idOrNameOffset();
                            if (id < IconGroupId.MIN_INT_ID || id > IconGroupId.MAX_INT_ID) {
                                continue;
                            }
                            if (rtIconSlices.containsKey(id)) {
                                continue;
                            }
                            ResourceSlice slice = resolveLanguageLeaf(
                                    channel, fileSize, mapper, entry.dataOrSubdirOffset(), state);
                            if (slice != null) {
                                rtIconSlices.put(id, slice);
                            }
                        }
                    } finally {
                        state.visitedStack.remove(rtIconDirFileOff);
                    }
                }
            } finally {
                state.visitedStack.remove(rootDirFileOffset);
            }
        }

        // Collect RT_GROUP_ICON entries (named entries first, then numeric IDs 1..65535)
        long rtGroupDirFileOff = mapper.resourceRelToFileOffset(rtGroupDirRel, DIR_HEADER_SIZE);
        if (rtGroupDirFileOff < 0L) {
            throw new IOException("Invalid RT_GROUP_ICON directory offset in " + fileName);
        }

        Map<IconGroupId, ResourceSlice> rawGroups = new LinkedHashMap<>();
        state.visitedStack.add(rootDirFileOffset);
        try {
            if (!state.visitedStack.add(rtGroupDirFileOff)) {
                throw new IOException("Cyclic resource directory detected in " + fileName);
            }
            try {
                List<DirEntry> groupEntries = readDirectoryEntries(
                        channel, fileSize, rtGroupDirFileOff, 2, state);
                for (DirEntry entry : groupEntries) {
                    if (rawGroups.size() >= MAX_TOTAL_GROUPS) {
                        break;
                    }
                    if (!entry.isSubdirectory()) {
                        continue;
                    }
                    IconGroupId groupId;
                    if (entry.isNamed()) {
                        String name = readResourceString(
                                channel, fileSize, mapper, entry.idOrNameOffset());
                        if (name == null || name.isBlank()) {
                            continue;
                        }
                        groupId = IconGroupId.ofName(name);
                    } else {
                        long rawId = entry.idOrNameOffset();
                        if (rawId < IconGroupId.MIN_INT_ID || rawId > IconGroupId.MAX_INT_ID) {
                            continue;
                        }
                        groupId = IconGroupId.ofInt((int) rawId);
                    }
                    if (rawGroups.containsKey(groupId)) {
                        continue;
                    }
                    ResourceSlice slice = resolveLanguageLeaf(
                            channel, fileSize, mapper, entry.dataOrSubdirOffset(), state);
                    if (slice != null) {
                        rawGroups.put(groupId, slice);
                    }
                }
            } finally {
                state.visitedStack.remove(rtGroupDirFileOff);
            }
        } finally {
            state.visitedStack.remove(rootDirFileOffset);
        }

        if (rawGroups.isEmpty()) {
            throw new IOException(noIconResourcesMessage(fileName));
        }

        // 7. Parse GRPICONDIR structures & build index
        List<IconLibraryEntry> publicEntries = new ArrayList<>();
        Map<IconGroupId, IndexedGroup> indexedGroups = new LinkedHashMap<>();
        int skippedGroupCount = 0;

        for (Map.Entry<IconGroupId, ResourceSlice> mapEntry : rawGroups.entrySet()) {
            IconGroupId groupId = mapEntry.getKey();
            ResourceSlice groupSlice = mapEntry.getValue();
            if (groupSlice.size() < GRPICONDIR_SIZE || groupSlice.size() > MAX_FRAME_BYTES) {
                skippedGroupCount++;
                continue;
            }
            byte[] grpBytes;
            try {
                grpBytes = readFully(channel, fileSize, groupSlice.fileOffset(), groupSlice.size());
            } catch (IOException ex) {
                skippedGroupCount++;
                continue;
            }

            ParsedGroup parsed = parseGroupIconDir(grpBytes, rtIconSlices);
            if (parsed == null || parsed.frames().isEmpty()) {
                skippedGroupCount++;
                continue;
            }

            List<IndexedFrame> ranked = rankFrames(parsed.frames());
            IndexedFrame best = ranked.get(0);

            List<IconLibraryFrameInfo> frameInfos = new ArrayList<>(parsed.frames().size());
            for (IndexedFrame frame : parsed.frames()) {
                frameInfos.add(new IconLibraryFrameInfo(
                        frame.width(),
                        frame.height(),
                        frame.bitCount(),
                        frame.size(),
                        frame.rtIconId()));
            }

            int index = publicEntries.size();
            publicEntries.add(new IconLibraryEntry(
                    index,
                    groupId,
                    best.width(),
                    best.height(),
                    best.effectiveBitCount(),
                    frameInfos,
                    parsed.skippedFrames()));
            indexedGroups.put(groupId, new IndexedGroup(groupId, parsed.frames()));
        }

        if (publicEntries.isEmpty()) {
            throw new IOException("No readable icon groups found in " + fileName);
        }

        return new PeResourceIndex(
                publicEntries,
                indexedGroups,
                skippedGroupCount,
                pe64,
                fileSize,
                lastModifiedMillis);
    }

    private static ParsedGroup parseGroupIconDir(
            byte[] grpBytes,
            Map<Integer, ResourceSlice> rtIconSlices) {
        int idReserved = readU16LE(grpBytes, 0);
        int idType = readU16LE(grpBytes, 2);
        int idCount = readU16LE(grpBytes, 4);

        if (idReserved != 0 || idType != 1 || idCount < 1 || idCount > MAX_GROUP_FRAMES) {
            return null;
        }
        long requiredBytes = GRPICONDIR_SIZE + (long) idCount * GRPICONDIRENTRY_SIZE;
        if (requiredBytes > grpBytes.length) {
            return null;
        }

        List<IndexedFrame> frames = new ArrayList<>(idCount);
        int skippedFrames = 0;

        for (int i = 0; i < idCount; i++) {
            int off = GRPICONDIR_SIZE + i * GRPICONDIRENTRY_SIZE;
            int rawWidthByte = grpBytes[off] & 0xFF;
            int rawHeightByte = grpBytes[off + 1] & 0xFF;
            int colorCountByte = grpBytes[off + 2] & 0xFF;
            int reservedByte = grpBytes[off + 3] & 0xFF;
            int planes = readU16LE(grpBytes, off + 4);
            int bitCount = readU16LE(grpBytes, off + 6);
            int rtIconId = readU16LE(grpBytes, off + 12);

            ResourceSlice slice = rtIconSlices.get(rtIconId);
            if (slice == null || slice.size() <= 0 || slice.size() > MAX_FRAME_BYTES) {
                skippedFrames++;
                continue;
            }

            int width = rawWidthByte == 0 ? 256 : rawWidthByte;
            int height = rawHeightByte == 0 ? 256 : rawHeightByte;
            frames.add(new IndexedFrame(
                    rtIconId,
                    rawWidthByte,
                    rawHeightByte,
                    colorCountByte,
                    reservedByte,
                    planes,
                    bitCount,
                    width,
                    height,
                    slice.fileOffset(),
                    slice.size()));
        }

        return new ParsedGroup(frames, skippedFrames);
    }

    private static ResourceSlice resolveLanguageLeaf(
            FileChannel channel,
            long fileSize,
            SectionMapper mapper,
            long langDirRelOffset,
            TraversalState state) throws IOException {
        long langDirFileOff = mapper.resourceRelToFileOffset(langDirRelOffset, DIR_HEADER_SIZE);
        if (langDirFileOff < 0L) {
            return null;
        }
        if (!state.visitedStack.add(langDirFileOff)) {
            throw new IOException("Cyclic resource directory detected");
        }
        try {
            List<DirEntry> langEntries = readDirectoryEntries(channel, fileSize, langDirFileOff, 3, state);
            ResourceSlice enUs = null;
            ResourceSlice neutral = null;
            ResourceSlice firstValid = null;

            for (DirEntry entry : langEntries) {
                if (entry.isSubdirectory()) {
                    continue;
                }
                long dataEntryFileOff = mapper.resourceRelToFileOffset(
                        entry.dataOrSubdirOffset(), DATA_ENTRY_SIZE);
                if (dataEntryFileOff < 0L) {
                    continue;
                }
                byte[] dataEntry = readFully(channel, fileSize, dataEntryFileOff, DATA_ENTRY_SIZE);
                long dataRva = readU32LE(dataEntry, 0);
                long dataSize = readU32LE(dataEntry, 4);
                if (dataSize <= 0L || dataSize > MAX_FRAME_BYTES) {
                    continue;
                }
                long payloadFileOff = mapper.rvaToFileOffset(dataRva, dataSize);
                if (payloadFileOff < 0L) {
                    continue;
                }
                ResourceSlice slice = new ResourceSlice(payloadFileOff, (int) dataSize);
                if (firstValid == null) {
                    firstValid = slice;
                }
                if (!entry.isNamed()) {
                    long langId = entry.idOrNameOffset();
                    if (langId == LANG_EN_US && enUs == null) {
                        enUs = slice;
                        break;
                    }
                    if (langId == LANG_NEUTRAL && neutral == null) {
                        neutral = slice;
                    }
                }
            }

            if (enUs != null) {
                return enUs;
            }
            if (neutral != null) {
                return neutral;
            }
            return firstValid;
        } finally {
            state.visitedStack.remove(langDirFileOff);
        }
    }

    private static List<DirEntry> readDirectoryEntries(
            FileChannel channel,
            long fileSize,
            long dirFileOffset,
            int depth,
            TraversalState state) throws IOException {
        if (depth > MAX_DIRECTORY_DEPTH) {
            return List.of();
        }
        byte[] header = readFully(channel, fileSize, dirFileOffset, DIR_HEADER_SIZE);
        int namedCount = readU16LE(header, 12);
        int idCount = readU16LE(header, 14);
        long totalCountLong = (long) namedCount + idCount;
        if (totalCountLong <= 0L) {
            return List.of();
        }
        if (state.totalDirEntries + totalCountLong > MAX_DIR_ENTRIES) {
            throw new IOException("PE resource directory exceeds safety cap of " + MAX_DIR_ENTRIES + " entries");
        }
        long entriesBytes = totalCountLong * DIR_ENTRY_SIZE;
        long entriesOffset = dirFileOffset + DIR_HEADER_SIZE;
        if (entriesOffset + entriesBytes > fileSize) {
            throw new IOException("Truncated PE resource directory entries at offset " + dirFileOffset);
        }

        state.totalDirEntries += (int) totalCountLong;
        byte[] buf = readFully(channel, fileSize, entriesOffset, (int) entriesBytes);
        int totalCount = (int) totalCountLong;
        List<DirEntry> entries = new ArrayList<>(totalCount);
        for (int i = 0; i < totalCount; i++) {
            int off = i * DIR_ENTRY_SIZE;
            long rawName = readU32LE(buf, off);
            long rawOffset = readU32LE(buf, off + 4);
            boolean isNamed = (rawName & NAME_FLAG) != 0L;
            boolean isSubdir = (rawOffset & SUBDIR_FLAG) != 0L;
            entries.add(new DirEntry(isNamed, rawName & OFFSET_MASK, isSubdir, rawOffset & OFFSET_MASK));
        }
        return entries;
    }

    private static String readResourceString(
            FileChannel channel,
            long fileSize,
            SectionMapper mapper,
            long relStringOffset) throws IOException {
        long fileOff = mapper.resourceRelToFileOffset(relStringOffset, 2);
        if (fileOff < 0L) {
            return null;
        }
        byte[] lenBuf = readFully(channel, fileSize, fileOff, 2);
        int charCount = readU16LE(lenBuf, 0);
        if (charCount <= 0 || charCount > MAX_NAME_CHARS) {
            return null;
        }
        long byteCount = (long) charCount * 2L;
        if (fileOff + 2L + byteCount > fileSize) {
            return null;
        }
        byte[] strBytes = readFully(channel, fileSize, fileOff + 2L, (int) byteCount);
        return new String(strBytes, StandardCharsets.UTF_16LE);
    }

    private static byte[] readFully(
            FileChannel channel,
            long fileSize,
            long offset,
            int length) throws IOException {
        if (offset < 0L || length < 0 || offset + length > fileSize) {
            throw new IOException(
                    "PE read out of bounds: offset=" + offset + ", length=" + length + ", fileSize=" + fileSize);
        }
        byte[] data = new byte[length];
        ByteBuffer buffer = ByteBuffer.wrap(data);
        long pos = offset;
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, pos);
            if (read < 0) {
                throw new IOException("Unexpected EOF reading PE file at offset " + pos);
            }
            pos += read;
        }
        return data;
    }

    private static int readU16LE(byte[] buf, int offset) {
        return (buf[offset] & 0xFF) | ((buf[offset + 1] & 0xFF) << 8);
    }

    private static long readU32LE(byte[] buf, int offset) {
        return ((buf[offset] & 0xFFL))
                | ((buf[offset + 1] & 0xFFL) << 8)
                | ((buf[offset + 2] & 0xFFL) << 16)
                | ((buf[offset + 3] & 0xFFL) << 24);
    }

    private static String noIconResourcesMessage(String fileName) {
        if (fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".dll")) {
            return "No icon resources found in " + fileName
                    + ". On Windows 10/11, system DLLs are MUI stubs — try opening C:\\Windows\\SystemResources\\"
                    + fileName + ".mun instead.";
        }
        return "No icon resources found in " + fileName;
    }

    private static String fileNameOf(Path path) {
        Path name = path.getFileName();
        return name != null ? name.toString() : path.toString();
    }

    private static final class TraversalState {
        final Set<Long> visitedStack = new HashSet<>();
        int totalDirEntries;
    }

    private static final class Section {
        final long virtualSize;
        final long virtualAddress;
        final long sizeOfRawData;
        final long pointerToRawData;

        Section(long virtualSize, long virtualAddress, long sizeOfRawData, long pointerToRawData) {
            this.virtualSize = virtualSize;
            this.virtualAddress = virtualAddress;
            this.sizeOfRawData = sizeOfRawData;
            this.pointerToRawData = pointerToRawData;
        }
    }

    private static final class SectionMapper {
        private final List<Section> sections;
        private final long fileSize;
        private final long resourceRva;

        SectionMapper(List<Section> sections, long fileSize, long resourceRva) {
            this.sections = sections;
            this.fileSize = fileSize;
            this.resourceRva = resourceRva;
        }

        long resourceRelToFileOffset(long relOffset, long length) {
            if (relOffset < 0L || length < 0L) {
                return -1L;
            }
            long rva = resourceRva + relOffset;
            if (rva < resourceRva) {
                return -1L; // overflow
            }
            return rvaToFileOffset(rva, length);
        }

        long rvaToFileOffset(long rva, long length) {
            if (rva < 0L || length < 0L) {
                return -1L;
            }
            for (Section s : sections) {
                if (s.sizeOfRawData <= 0L || s.pointerToRawData <= 0L) {
                    continue;
                }
                long sectionSpan = s.virtualSize > 0L
                        ? Math.min(s.virtualSize, s.sizeOfRawData)
                        : s.sizeOfRawData;
                if (rva >= s.virtualAddress) {
                    long delta = rva - s.virtualAddress;
                    if (delta < sectionSpan && delta + length <= s.sizeOfRawData) {
                        long rawOffset = s.pointerToRawData + delta;
                        if (rawOffset >= 0L && rawOffset + length <= fileSize) {
                            return rawOffset;
                        }
                    }
                }
            }
            return -1L;
        }
    }

    private static final class DirEntry {
        private final boolean named;
        private final long idOrNameOffset;
        private final boolean subdirectory;
        private final long dataOrSubdirOffset;

        DirEntry(boolean named, long idOrNameOffset, boolean subdirectory, long dataOrSubdirOffset) {
            this.named = named;
            this.idOrNameOffset = idOrNameOffset;
            this.subdirectory = subdirectory;
            this.dataOrSubdirOffset = dataOrSubdirOffset;
        }

        boolean isNamed() {
            return named;
        }

        long idOrNameOffset() {
            return idOrNameOffset;
        }

        boolean isSubdirectory() {
            return subdirectory;
        }

        long dataOrSubdirOffset() {
            return dataOrSubdirOffset;
        }
    }

    private static final class ResourceSlice {
        private final long fileOffset;
        private final int size;

        ResourceSlice(long fileOffset, int size) {
            this.fileOffset = fileOffset;
            this.size = size;
        }

        long fileOffset() {
            return fileOffset;
        }

        int size() {
            return size;
        }
    }

    private static final class ParsedGroup {
        private final List<IndexedFrame> frames;
        private final int skippedFrames;

        ParsedGroup(List<IndexedFrame> frames, int skippedFrames) {
            this.frames = frames;
            this.skippedFrames = skippedFrames;
        }

        List<IndexedFrame> frames() {
            return frames;
        }

        int skippedFrames() {
            return skippedFrames;
        }
    }

    static final class IndexedFrame {
        private final int rtIconId;
        private final int rawWidthByte;
        private final int rawHeightByte;
        private final int colorCountByte;
        private final int reservedByte;
        private final int planes;
        private final int bitCount;
        private final int width;
        private final int height;
        private final long fileOffset;
        private final int size;

        IndexedFrame(
                int rtIconId,
                int rawWidthByte,
                int rawHeightByte,
                int colorCountByte,
                int reservedByte,
                int planes,
                int bitCount,
                int width,
                int height,
                long fileOffset,
                int size) {
            this.rtIconId = rtIconId;
            this.rawWidthByte = rawWidthByte;
            this.rawHeightByte = rawHeightByte;
            this.colorCountByte = colorCountByte;
            this.reservedByte = reservedByte;
            this.planes = planes;
            this.bitCount = bitCount;
            this.width = width;
            this.height = height;
            this.fileOffset = fileOffset;
            this.size = size;
        }

        int rtIconId() {
            return rtIconId;
        }

        int rawWidthByte() {
            return rawWidthByte;
        }

        int rawHeightByte() {
            return rawHeightByte;
        }

        int colorCountByte() {
            return colorCountByte;
        }

        int reservedByte() {
            return reservedByte;
        }

        int planes() {
            return planes;
        }

        int bitCount() {
            return bitCount;
        }

        int effectiveBitCount() {
            return bitCount == 0 ? 32 : bitCount;
        }

        int width() {
            return width;
        }

        int height() {
            return height;
        }

        long fileOffset() {
            return fileOffset;
        }

        int size() {
            return size;
        }
    }

    static final class IndexedGroup {
        private final IconGroupId groupId;
        private final List<IndexedFrame> frames;

        IndexedGroup(IconGroupId groupId, List<IndexedFrame> frames) {
            this.groupId = groupId;
            this.frames = List.copyOf(frames);
        }

        IconGroupId groupId() {
            return groupId;
        }

        List<IndexedFrame> frames() {
            return frames;
        }
    }

    static final class PeResourceIndex {
        private final List<IconLibraryEntry> entries;
        private final Map<IconGroupId, IndexedGroup> groupsById;
        private final int skippedGroupCount;
        private final boolean pe64;
        private final long indexedFileSize;
        private final long indexedLastModifiedMillis;

        PeResourceIndex(
                List<IconLibraryEntry> entries,
                Map<IconGroupId, IndexedGroup> groupsById,
                int skippedGroupCount,
                boolean pe64,
                long indexedFileSize,
                long indexedLastModifiedMillis) {
            this.entries = List.copyOf(entries);
            this.groupsById = Map.copyOf(groupsById);
            this.skippedGroupCount = skippedGroupCount;
            this.pe64 = pe64;
            this.indexedFileSize = indexedFileSize;
            this.indexedLastModifiedMillis = indexedLastModifiedMillis;
        }

        List<IconLibraryEntry> entries() {
            return entries;
        }

        IndexedGroup findGroup(IconGroupId groupId) {
            return groupsById.get(groupId);
        }

        int skippedGroupCount() {
            return skippedGroupCount;
        }

        boolean isPe64() {
            return pe64;
        }

        long indexedFileSize() {
            return indexedFileSize;
        }

        long indexedLastModifiedMillis() {
            return indexedLastModifiedMillis;
        }
    }
}
