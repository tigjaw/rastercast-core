package com.tigjaw.rastercast.core;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * Supported raster image formats for reading and writing in RasterCast.
 */
public enum ImageFormat {
    PNG("png", "PNG (.png)", "png", true, false, List.of("png")),
    JPG("jpg", "JPEG (.jpg)", "jpg", false, true, List.of("jpg", "jpeg")),
    GIF("gif", "GIF (.gif)", "gif", true, false, List.of("gif")),
    TIF("tif", "TIFF (.tif)", "tif", true, false, List.of("tif", "tiff")),
    BMP("bmp", "BMP (.bmp)", "bmp", false, false, List.of("bmp")),
    ICO("ico", "ICO (.ico)", null, true, false, List.of("ico"));

    private static final List<String> ALL_EXTENSIONS;

    static {
        List<String> all = new ArrayList<>();
        for (ImageFormat format : values()) {
            all.addAll(format.extensions);
        }
        ALL_EXTENSIONS = Collections.unmodifiableList(all);
    }

    private final String primaryExtension;
    private final String displayName;
    private final String imageIoName;
    private final boolean supportsAlpha;
    private final boolean supportsCompressionQuality;
    private final List<String> extensions;

    ImageFormat(
            String primaryExtension,
            String displayName,
            String imageIoName,
            boolean supportsAlpha,
            boolean supportsCompressionQuality,
            List<String> extensions) {
        this.primaryExtension = primaryExtension;
        this.displayName = displayName;
        this.imageIoName = imageIoName;
        this.supportsAlpha = supportsAlpha;
        this.supportsCompressionQuality = supportsCompressionQuality;
        this.extensions = List.copyOf(extensions);
    }

    /**
     * Returns the canonical lowercase file extension without a leading dot (e.g. {@code "jpg"}).
     */
    public String primaryExtension() {
        return primaryExtension;
    }

    /**
     * Returns a user-friendly format label (e.g. {@code "JPEG (.jpg)"}).
     */
    public String displayName() {
        return displayName;
    }

    /**
     * Returns the {@code ImageIO} format name, or {@code null} for formats handled outside
     * {@code ImageIO} (such as {@link #ICO}).
     */
    public String imageIoName() {
        return imageIoName;
    }

    /**
     * Returns whether this format natively supports an alpha/transparency channel.
     */
    public boolean supportsAlpha() {
        return supportsAlpha;
    }

    /**
     * Returns whether this format supports configurable lossy compression quality.
     */
    public boolean supportsCompressionQuality() {
        return supportsCompressionQuality;
    }

    /**
     * Returns an unmodifiable list of accepted lowercase file extensions (without leading dot).
     */
    public List<String> extensions() {
        return extensions;
    }

    /**
     * Returns {@code true} if {@code ext} matches any extension accepted by this format
     * (case-insensitive).
     */
    public boolean matchesExtension(String ext) {
        if (ext == null || ext.isEmpty()) {
            return false;
        }
        String normalized = ext.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return false;
        }
        return extensions.contains(normalized);
    }

    /**
     * Resolves an {@link ImageFormat} from a file extension without a leading dot.
     */
    public static Optional<ImageFormat> fromExtension(String ext) {
        if (ext == null || ext.isEmpty()) {
            return Optional.empty();
        }
        String normalized = ext.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return Optional.empty();
        }
        for (ImageFormat format : values()) {
            if (format.extensions.contains(normalized)) {
                return Optional.of(format);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves an {@link ImageFormat} from the extension of {@code path}'s file name.
     * Rejects extensionless names (e.g. {@code png}), dotfiles (e.g. {@code .png}),
     * and names ending with a trailing dot (e.g. {@code photo.}).
     */
    public static Optional<ImageFormat> fromPath(Path path) {
        if (path == null) {
            return Optional.empty();
        }
        Path fileNamePath = path.getFileName();
        if (fileNamePath == null) {
            return Optional.empty();
        }
        String fileName = fileNamePath.toString();
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex <= 0 || dotIndex >= fileName.length() - 1) {
            return Optional.empty();
        }
        String ext = fileName.substring(dotIndex + 1);
        return fromExtension(ext);
    }

    /**
     * Returns {@code true} if {@code path} has a recognized supported image extension.
     */
    public static boolean isSupported(Path path) {
        return fromPath(path).isPresent();
    }

    /**
     * Extracts the base file name (stem) without its final extension.
     * Multi-dot names such as {@code my.vacation.photo.png} yield {@code my.vacation.photo}.
     * Dotfiles such as {@code .png} and extensionless names such as {@code photo} are returned
     * intact; trailing dots such as {@code photo.} are trimmed.
     */
    public static String extractBaseName(Path path) {
        Objects.requireNonNull(path, "path must not be null");
        Path fileNamePath = path.getFileName();
        if (fileNamePath == null) {
            throw new IllegalArgumentException("Path has no file name: " + path);
        }
        String fileName = fileNamePath.toString();
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex <= 0) {
            return fileName;
        }
        return fileName.substring(0, dotIndex);
    }

    /**
     * Returns an unmodifiable list of all supported lowercase extensions across all formats.
     */
    public static List<String> allExtensions() {
        return ALL_EXTENSIONS;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
