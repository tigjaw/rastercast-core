package com.tigjaw.rastercast.core;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * Pure-Java writer for valid Windows PE32 resource-only DLLs ({@code .dll} / {@code .icl})
 * containing {@code RT_ICON} (type 3) and {@code RT_GROUP_ICON} (type 14) resources.
 */
final class PeResourceWriter {

    static final int RT_ICON = 3;
    static final int RT_GROUP_ICON = 14;
    static final int LANG_EN_US = 0x0409;

    static final int PE_HEADER_OFFSET = 0x80;
    static final int SECTION_ALIGNMENT = 0x1000;
    static final int FILE_ALIGNMENT = 0x0200;
    static final int RSRC_RVA = 0x1000;
    static final int RSRC_RAW_OFFSET = 0x0200;

    private static final int IMAGE_FILE_MACHINE_I386 = 0x014C;
    private static final int COFF_CHARACTERISTICS = 0x2102; // EXECUTABLE_IMAGE | 32BIT_MACHINE | DLL
    private static final int OPTIONAL_HEADER_SIZE = 0x00E0; // 224 bytes (PE32)
    private static final int PE32_MAGIC = 0x010B;
    private static final int IMAGE_BASE = 0x10000000;
    private static final int SUBSYSTEM_WINDOWS_GUI = 2;
    private static final int DLL_CHARACTERISTICS = 0x0540; // DYNAMIC_BASE | NX_COMPAT | NO_SEH
    private static final int RSRC_SECTION_CHARACTERISTICS = 0x40000040; // INITIALIZED_DATA | MEM_READ

    private static final int DIR_HEADER_SIZE = 16;
    private static final int DIR_ENTRY_SIZE = 8;
    private static final int DATA_ENTRY_SIZE = 16;
    private static final int SUBDIR_FLAG = 0x80000000;
    private static final int MAX_RESOURCE_COUNT = 65535;

    private PeResourceWriter() {
    }

    /**
     * Builds a complete Windows PE32 resource-only DLL binary containing {@code rtIcons}
     * (assigned sequential integer IDs {@code 1..rtIcons.size()}) and {@code rtGroupIcons}
     * (assigned sequential integer IDs {@code 1..rtGroupIcons.size()}).
     */
    static byte[] buildResourceDll(List<byte[]> rtIcons, List<byte[]> rtGroupIcons) {
        Objects.requireNonNull(rtIcons, "rtIcons must not be null");
        Objects.requireNonNull(rtGroupIcons, "rtGroupIcons must not be null");
        if (rtIcons.isEmpty() || rtGroupIcons.isEmpty()) {
            throw new IllegalArgumentException("Icon library must contain at least one icon and group resource");
        }
        if (rtIcons.size() > MAX_RESOURCE_COUNT) {
            throw new IllegalArgumentException(
                    "Total icon frames (" + rtIcons.size() + ") exceeds PE uint16 resource ID limit (65535)");
        }
        if (rtGroupIcons.size() > MAX_RESOURCE_COUNT) {
            throw new IllegalArgumentException(
                    "Total icon groups (" + rtGroupIcons.size() + ") exceeds PE uint16 resource ID limit (65535)");
        }

        byte[] rsrcContent = buildRsrcSection(rtIcons, rtGroupIcons);
        int rsrcVirtualSize = rsrcContent.length;
        int rawRsrcSize = alignUp(rsrcVirtualSize, FILE_ALIGNMENT);
        int sizeOfImage = RSRC_RVA + alignUp(rsrcVirtualSize, SECTION_ALIGNMENT);

        byte[] pe = new byte[RSRC_RAW_OFFSET + rawRsrcSize];

        // --- DOS Header (0x00..0x3F) + zero stub (0x40..0x7F) ---
        IcoFrameEncoder.putU16LE(pe, 0x00, 0x5A4D);           // e_magic = "MZ"
        IcoFrameEncoder.putU32LE(pe, 0x3C, PE_HEADER_OFFSET); // e_lfanew = 0x80

        // --- PE Signature (0x80..0x83) ---
        pe[0x80] = 'P';
        pe[0x81] = 'E';
        pe[0x82] = 0;
        pe[0x83] = 0;

        // --- COFF File Header (0x84..0x97, 20 bytes) ---
        int timestamp = (int) (System.currentTimeMillis() / 1000L);
        IcoFrameEncoder.putU16LE(pe, 0x84, IMAGE_FILE_MACHINE_I386); // Machine
        IcoFrameEncoder.putU16LE(pe, 0x86, 1);                       // NumberOfSections
        IcoFrameEncoder.putU32LE(pe, 0x88, timestamp);               // TimeDateStamp
        IcoFrameEncoder.putU32LE(pe, 0x8C, 0);                       // PointerToSymbolTable
        IcoFrameEncoder.putU32LE(pe, 0x90, 0);                       // NumberOfSymbols
        IcoFrameEncoder.putU16LE(pe, 0x94, OPTIONAL_HEADER_SIZE);    // SizeOfOptionalHeader
        IcoFrameEncoder.putU16LE(pe, 0x96, COFF_CHARACTERISTICS);    // Characteristics

        // --- PE32 Optional Header (0x98..0x177, 224 bytes) ---
        IcoFrameEncoder.putU16LE(pe, 0x98, PE32_MAGIC);            // Magic
        pe[0x9A] = 14;                                             // MajorLinkerVersion
        pe[0x9B] = 0;                                              // MinorLinkerVersion
        IcoFrameEncoder.putU32LE(pe, 0x9C, 0);                     // SizeOfCode
        IcoFrameEncoder.putU32LE(pe, 0xA0, rawRsrcSize);           // SizeOfInitializedData
        IcoFrameEncoder.putU32LE(pe, 0xA4, 0);                     // SizeOfUninitializedData
        IcoFrameEncoder.putU32LE(pe, 0xA8, 0);                     // AddressOfEntryPoint
        IcoFrameEncoder.putU32LE(pe, 0xAC, 0);                     // BaseOfCode
        IcoFrameEncoder.putU32LE(pe, 0xB0, 0);                     // BaseOfData

        IcoFrameEncoder.putU32LE(pe, 0xB4, IMAGE_BASE);            // ImageBase
        IcoFrameEncoder.putU32LE(pe, 0xB8, SECTION_ALIGNMENT);     // SectionAlignment
        IcoFrameEncoder.putU32LE(pe, 0xBC, FILE_ALIGNMENT);        // FileAlignment
        IcoFrameEncoder.putU16LE(pe, 0xC0, 6);                     // MajorOperatingSystemVersion
        IcoFrameEncoder.putU16LE(pe, 0xC2, 0);                     // MinorOperatingSystemVersion
        IcoFrameEncoder.putU16LE(pe, 0xC4, 1);                     // MajorImageVersion
        IcoFrameEncoder.putU16LE(pe, 0xC6, 0);                     // MinorImageVersion
        IcoFrameEncoder.putU16LE(pe, 0xC8, 6);                     // MajorSubsystemVersion
        IcoFrameEncoder.putU16LE(pe, 0xCA, 0);                     // MinorSubsystemVersion
        IcoFrameEncoder.putU32LE(pe, 0xCC, 0);                     // Win32VersionValue
        IcoFrameEncoder.putU32LE(pe, 0xD0, sizeOfImage);           // SizeOfImage
        IcoFrameEncoder.putU32LE(pe, 0xD4, RSRC_RAW_OFFSET);       // SizeOfHeaders
        IcoFrameEncoder.putU32LE(pe, 0xD8, 0);                     // CheckSum
        IcoFrameEncoder.putU16LE(pe, 0xDC, SUBSYSTEM_WINDOWS_GUI); // Subsystem
        IcoFrameEncoder.putU16LE(pe, 0xDE, DLL_CHARACTERISTICS);   // DllCharacteristics
        IcoFrameEncoder.putU32LE(pe, 0xE0, 0x00100000);            // SizeOfStackReserve
        IcoFrameEncoder.putU32LE(pe, 0xE4, 0x00001000);            // SizeOfStackCommit
        IcoFrameEncoder.putU32LE(pe, 0xE8, 0x00100000);            // SizeOfHeapReserve
        IcoFrameEncoder.putU32LE(pe, 0xEC, 0x00001000);            // SizeOfHeapCommit
        IcoFrameEncoder.putU32LE(pe, 0xF0, 0);                     // LoaderFlags
        IcoFrameEncoder.putU32LE(pe, 0xF4, 16);                    // NumberOfRvaAndSizes

        // Data Directory [2]: Resource Table @ 0x108
        IcoFrameEncoder.putU32LE(pe, 0x108, RSRC_RVA);             // VirtualAddress
        IcoFrameEncoder.putU32LE(pe, 0x10C, rsrcVirtualSize);      // Size

        // --- .rsrc Section Header (0x178..0x19F, 40 bytes) ---
        byte[] sectionName = ".rsrc".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(sectionName, 0, pe, 0x178, sectionName.length);
        IcoFrameEncoder.putU32LE(pe, 0x180, rsrcVirtualSize);              // VirtualSize
        IcoFrameEncoder.putU32LE(pe, 0x184, RSRC_RVA);                     // VirtualAddress
        IcoFrameEncoder.putU32LE(pe, 0x188, rawRsrcSize);                  // SizeOfRawData
        IcoFrameEncoder.putU32LE(pe, 0x18C, RSRC_RAW_OFFSET);              // PointerToRawData
        IcoFrameEncoder.putU32LE(pe, 0x19C, RSRC_SECTION_CHARACTERISTICS); // Characteristics

        // --- .rsrc Section Data (0x0200..) ---
        System.arraycopy(rsrcContent, 0, pe, RSRC_RAW_OFFSET, rsrcVirtualSize);
        return pe;
    }

    private static byte[] buildRsrcSection(List<byte[]> rtIcons, List<byte[]> rtGroupIcons) {
        int iconCount = rtIcons.size();
        int groupCount = rtGroupIcons.size();
        int totalLeaves = iconCount + groupCount;

        // Level 1: Root directory with 2 ID entries (RT_ICON=3, RT_GROUP_ICON=14)
        int level1Size = DIR_HEADER_SIZE + 2 * DIR_ENTRY_SIZE; // 32 bytes

        // Level 2: One directory for RT_ICON (1..iconCount), one for RT_GROUP_ICON (1..groupCount)
        int level2IconOffset = level1Size;
        int level2IconSize = DIR_HEADER_SIZE + iconCount * DIR_ENTRY_SIZE;
        int level2GroupOffset = level2IconOffset + level2IconSize;
        int level2GroupSize = DIR_HEADER_SIZE + groupCount * DIR_ENTRY_SIZE;

        // Level 3: One single-language (0x0409) directory per resource leaf
        int level3BaseOffset = level2GroupOffset + level2GroupSize;
        int level3EntrySize = DIR_HEADER_SIZE + DIR_ENTRY_SIZE; // 24 bytes each
        int level3TotalSize = totalLeaves * level3EntrySize;

        // Leaf IMAGE_RESOURCE_DATA_ENTRY table (16 bytes each)
        int dataEntriesBaseOffset = level3BaseOffset + level3TotalSize;
        int dataEntriesTotalSize = totalLeaves * DATA_ENTRY_SIZE;

        // Payloads (each 4-byte aligned)
        int payloadsBaseOffset = alignUp(dataEntriesBaseOffset + dataEntriesTotalSize, 4);
        int[] payloadOffsets = new int[totalLeaves];
        long cursor = payloadsBaseOffset;
        for (int i = 0; i < iconCount; i++) {
            byte[] payload = Objects.requireNonNull(rtIcons.get(i), "rtIcon payload must not be null");
            payloadOffsets[i] = (int) cursor;
            cursor = alignUpLong(cursor + payload.length, 4);
        }
        for (int j = 0; j < groupCount; j++) {
            byte[] payload = Objects.requireNonNull(rtGroupIcons.get(j), "rtGroupIcon payload must not be null");
            payloadOffsets[iconCount + j] = (int) cursor;
            cursor = alignUpLong(cursor + payload.length, 4);
        }

        if (cursor > (long) Integer.MAX_VALUE - SECTION_ALIGNMENT - RSRC_RVA) {
            throw new IllegalArgumentException("Resource section exceeds maximum PE size");
        }

        byte[] rsrc = new byte[(int) cursor];

        // Write Level 1 directory (sorted ascending: RT_ICON=3, RT_GROUP_ICON=14)
        writeDirectoryHeader(rsrc, 0, 2);
        writeDirectoryEntry(rsrc, DIR_HEADER_SIZE, RT_ICON, SUBDIR_FLAG | level2IconOffset);
        writeDirectoryEntry(rsrc, DIR_HEADER_SIZE + DIR_ENTRY_SIZE, RT_GROUP_ICON, SUBDIR_FLAG | level2GroupOffset);

        // Write Level 2 RT_ICON directory (IDs 1..iconCount)
        writeDirectoryHeader(rsrc, level2IconOffset, iconCount);
        for (int i = 0; i < iconCount; i++) {
            int l3Off = level3BaseOffset + i * level3EntrySize;
            writeDirectoryEntry(
                    rsrc,
                    level2IconOffset + DIR_HEADER_SIZE + i * DIR_ENTRY_SIZE,
                    i + 1,
                    SUBDIR_FLAG | l3Off);
        }

        // Write Level 2 RT_GROUP_ICON directory (IDs 1..groupCount)
        writeDirectoryHeader(rsrc, level2GroupOffset, groupCount);
        for (int j = 0; j < groupCount; j++) {
            int leafIdx = iconCount + j;
            int l3Off = level3BaseOffset + leafIdx * level3EntrySize;
            writeDirectoryEntry(
                    rsrc,
                    level2GroupOffset + DIR_HEADER_SIZE + j * DIR_ENTRY_SIZE,
                    j + 1,
                    SUBDIR_FLAG | l3Off);
        }

        // Write Level 3 language directories & leaf IMAGE_RESOURCE_DATA_ENTRY structs + payloads
        for (int leafIdx = 0; leafIdx < totalLeaves; leafIdx++) {
            int l3Off = level3BaseOffset + leafIdx * level3EntrySize;
            int dataEntryOff = dataEntriesBaseOffset + leafIdx * DATA_ENTRY_SIZE;

            writeDirectoryHeader(rsrc, l3Off, 1);
            writeDirectoryEntry(rsrc, l3Off + DIR_HEADER_SIZE, LANG_EN_US, dataEntryOff);

            byte[] payload = leafIdx < iconCount
                    ? rtIcons.get(leafIdx)
                    : rtGroupIcons.get(leafIdx - iconCount);
            int payloadRelOff = payloadOffsets[leafIdx];

            // IMAGE_RESOURCE_DATA_ENTRY: OffsetToData is an RVA (RSRC_RVA + relative offset)
            IcoFrameEncoder.putU32LE(rsrc, dataEntryOff, RSRC_RVA + payloadRelOff);
            IcoFrameEncoder.putU32LE(rsrc, dataEntryOff + 4, payload.length);
            IcoFrameEncoder.putU32LE(rsrc, dataEntryOff + 8, 0);  // CodePage
            IcoFrameEncoder.putU32LE(rsrc, dataEntryOff + 12, 0); // Reserved

            System.arraycopy(payload, 0, rsrc, payloadRelOff, payload.length);
        }

        return rsrc;
    }

    private static void writeDirectoryHeader(byte[] buf, int offset, int idEntryCount) {
        // Characteristics (4), TimeDateStamp (4), MajorVersion (2), MinorVersion (2),
        // NumberOfNamedEntries (2) are all 0; NumberOfIdEntries at +14.
        IcoFrameEncoder.putU16LE(buf, offset + 14, idEntryCount);
    }

    private static void writeDirectoryEntry(byte[] buf, int offset, int id, int offsetToData) {
        IcoFrameEncoder.putU32LE(buf, offset, id);
        IcoFrameEncoder.putU32LE(buf, offset + 4, offsetToData);
    }

    static int alignUp(int value, int alignment) {
        int remainder = value % alignment;
        return remainder == 0 ? value : value + (alignment - remainder);
    }

    private static long alignUpLong(long value, long alignment) {
        long remainder = value % alignment;
        return remainder == 0 ? value : value + (alignment - remainder);
    }
}
