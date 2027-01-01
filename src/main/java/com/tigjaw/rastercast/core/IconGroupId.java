package com.tigjaw.rastercast.core;

import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable identifier for a Windows {@code RT_GROUP_ICON} resource entry: either an unsigned
 * 16-bit integer ID ({@code 1..65535}) or a UTF-16LE resource name string.
 */
public final class IconGroupId {

    public static final int MIN_INT_ID = 1;
    public static final int MAX_INT_ID = 65535;
    private static final int MAX_TOKEN_LENGTH = 64;

    private static final Pattern ILLEGAL_FILE_CHARS = Pattern.compile("[<>:\"/\\\\|?*\\x00-\\x1F]");

    private static final Set<String> WINDOWS_RESERVED_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    private final boolean numeric;
    private final int intId;
    private final String name;

    private IconGroupId(boolean numeric, int intId, String name) {
        this.numeric = numeric;
        this.intId = intId;
        this.name = name;
    }

    /**
     * Creates a numeric group identifier in the Windows PE uint16 range {@code 1..65535}.
     *
     * @throws IllegalArgumentException if {@code id} is outside {@code 1..65535}
     */
    public static IconGroupId ofInt(int id) {
        if (id < MIN_INT_ID || id > MAX_INT_ID) {
            throw new IllegalArgumentException(
                    "Icon group integer ID must be within " + MIN_INT_ID + ".." + MAX_INT_ID + ", got: " + id);
        }
        return new IconGroupId(true, id, null);
    }

    /**
     * Creates a named group identifier from a non-null, non-blank resource name.
     *
     * @throws IllegalArgumentException if {@code name} is null or blank
     */
    public static IconGroupId ofName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Icon group name must not be null or blank");
        }
        return new IconGroupId(false, 0, name);
    }

    /**
     * Returns {@code true} if this identifier represents an integer resource ID.
     */
    public boolean isNumeric() {
        return numeric;
    }

    /**
     * Returns the unsigned 16-bit resource ID ({@code 1..65535}).
     *
     * @throws IllegalStateException if this identifier is named rather than numeric
     */
    public int intId() {
        if (!numeric) {
            throw new IllegalStateException("IconGroupId is named ('" + name + "'), not numeric");
        }
        return intId;
    }

    /**
     * Returns the resource name string, or {@code null} if this identifier is numeric.
     */
    public String name() {
        return numeric ? null : name;
    }

    /**
     * Returns a human-readable display label (e.g. {@code "ID 101"} or {@code "MAINICON"}).
     */
    public String displayLabel() {
        return numeric ? ("ID " + intId) : name;
    }

    /**
     * Returns a collision-free canonical token suitable for cache/deduplication keys
     * (e.g. {@code "id:101"} or {@code "name:MAINICON"}).
     */
    public String canonicalToken() {
        return numeric ? ("id:" + intId) : ("name:" + name);
    }

    /**
     * Returns a Windows-safe filename token (e.g. {@code "id101"} or a sanitized resource name).
     */
    public String fileNameToken() {
        return numeric ? ("id" + intId) : sanitizeFileNameToken(name);
    }

    /**
     * Sanitizes an arbitrary string into a safe Windows filename token.
     * <p>
     * Replaces Windows-illegal characters ({@code < > : " / \ | ? *} and control chars
     * {@code 0x00..0x1F}) with {@code '_'}, trims trailing spaces and dots, truncates to
     * 64 characters, prefixes {@code '_'} for reserved Windows device names ({@code CON},
     * {@code PRN}, {@code AUX}, {@code NUL}, {@code COM1..9}, {@code LPT1..9}), and falls
     * back to {@code "icon"} if the resulting token is empty.
     */
    public static String sanitizeFileNameToken(String raw) {
        if (raw == null || raw.isBlank()) {
            return "icon";
        }
        String sanitized = ILLEGAL_FILE_CHARS.matcher(raw).replaceAll("_").trim();
        sanitized = trimTrailingSpacesAndDots(sanitized);
        if (sanitized.length() > MAX_TOKEN_LENGTH) {
            sanitized = sanitized.substring(0, MAX_TOKEN_LENGTH);
            sanitized = trimTrailingSpacesAndDots(sanitized);
        }
        if (sanitized.isEmpty()) {
            return "icon";
        }
        if (isWindowsReservedName(sanitized)) {
            sanitized = "_" + sanitized;
            if (sanitized.length() > MAX_TOKEN_LENGTH) {
                sanitized = sanitized.substring(0, MAX_TOKEN_LENGTH);
                sanitized = trimTrailingSpacesAndDots(sanitized);
            }
        }
        return sanitized.isEmpty() ? "icon" : sanitized;
    }

    private static String trimTrailingSpacesAndDots(String value) {
        int end = value.length();
        while (end > 0) {
            char ch = value.charAt(end - 1);
            if (ch == ' ' || ch == '.') {
                end--;
            } else {
                break;
            }
        }
        return end == value.length() ? value : value.substring(0, end);
    }

    private static boolean isWindowsReservedName(String token) {
        String upper = token.toUpperCase(Locale.ROOT);
        if (WINDOWS_RESERVED_NAMES.contains(upper)) {
            return true;
        }
        int dot = upper.indexOf('.');
        if (dot > 0) {
            return WINDOWS_RESERVED_NAMES.contains(upper.substring(0, dot));
        }
        return false;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof IconGroupId)) {
            return false;
        }
        IconGroupId that = (IconGroupId) o;
        if (numeric != that.numeric) {
            return false;
        }
        return numeric ? (intId == that.intId) : Objects.equals(name, that.name);
    }

    @Override
    public int hashCode() {
        return numeric ? Objects.hash(true, intId) : Objects.hash(false, name);
    }

    @Override
    public String toString() {
        return canonicalToken();
    }
}
