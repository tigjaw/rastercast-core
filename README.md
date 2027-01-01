# RasterCast Core

A **100% pure Java 11+**, **zero-dependency**, headless image-conversion and Windows icon library (`com.tigjaw.rastercast.core`).

`rastercast-core` powers the RasterCast desktop application and can be embedded directly in any Java 11+ project with zero Swing dependencies and zero third-party JARs.

---

## Features

- **Raster Image Conversion (Read & Write):** `PNG`, `JPG` / `JPEG`, `GIF`, `TIF` / `TIFF`, `BMP`, and `ICO`.
- **Pure-Java `.ico` Codec:**
  - **Decoder:** Reads PNG-compressed frames (`256×256`, etc.), 32-bit BGRA DIBs (including legacy all-zero-alpha XRGB fallback via the 1-bpp AND mask), 24-bit BGR DIBs, and 8-bit/4-bit/1-bit indexed DIBs.
  - **Encoder:** Writes hybrid multi-resolution `.ico` files using 32-bit BGRA DIB frames (`≤ 128 px`) and PNG compression (`256 px`).
- **Pure-Java Windows PE32 / PE32+ `.dll` / `.icl` Icon Library Reader & Writer:**
  - **Reader:** Streams 32-bit (PE32) and 64-bit (PE32+) `.dll` / `.icl` files over a single `FileChannel` with strict safety caps, multi-section RVA mapping, UTF-16LE named and numeric `RT_GROUP_ICON` identifiers, deterministic language preference (`en-US` → Neutral → first valid), and resilient skipping of broken frames/groups.
  - **Writer:** Compiles cropped images or untouched library icons (with lossless `RT_ICON` payload passthrough) into a standard resource-only Windows PE32 `.dll` or `.icl` file (`RT_ICON` + `RT_GROUP_ICON`) readable directly by Windows Explorer and `shell32.dll!ExtractIconExW`.
- **Standalone `.png` & `.ico` Extraction:** Export cropped, masked, or lossless library icons as individual `.ico` files or full-alpha `.png` files with Windows-safe filename sanitization.
- **Batch Resize & Compression Quality:** Optional proportional resizing (`PERCENTAGE`, `MAX_EDGE`, `MAX_WIDTH`, `MAX_HEIGHT`, `FIT_WITHIN`, with optional upscaling on pixel-bound modes) and configurable lossy JPEG compression quality (`10%–100%`).
- **Icon Shape Masks & Padding:** Vector silhouette masking (`Square`, `Rounded` with configurable corner radius, continuous `Squircle`, and `Circle`) plus optional inner padding (`0%–25%`) applied per mipmap.
- **Automatic Non-Upscaling Mipmaps:** Generates crisp standard Windows icon sizes (`16, 24, 32, 48, 64, 128, 256 px`) capped at each cropped image's natural size.
- **Safety Built In:** Atomic sibling temp-file writes, alpha-to-white flattening for opaque targets (`JPG`/`BMP`), in-place same-format protection, configurable conflict policies (`RENAME_UNIQUE`, `SKIP`, `OVERWRITE`), verified-only original deletion, progress callbacks, and cooperative cancellation.

---

## Usage Examples

```java
import com.tigjaw.rastercast.core.BatchConversionResult;
import com.tigjaw.rastercast.core.ConflictPolicy;
import com.tigjaw.rastercast.core.ConversionOptions;
import com.tigjaw.rastercast.core.IconExportResult;
import com.tigjaw.rastercast.core.IconLibraryResult;
import com.tigjaw.rastercast.core.IconMaskShape;
import com.tigjaw.rastercast.core.IconMaskSpec;
import com.tigjaw.rastercast.core.IconSourceSpec;
import com.tigjaw.rastercast.core.ImageFormat;
import com.tigjaw.rastercast.core.RasterCast;
import com.tigjaw.rastercast.core.ResizeSpec;

import java.awt.Rectangle;
import java.nio.file.Path;
import java.util.List;

// 1. Batch convert images to JPG with resize and explicit quality
ConversionOptions options = ConversionOptions.builder(ImageFormat.JPG)
        .resizeSpec(ResizeSpec.fitWithin(1920, 1080))
        .compressionQuality(0.85f)
        .conflictPolicy(ConflictPolicy.RENAME_UNIQUE)
        .deleteOriginals(false)
        .build();

BatchConversionResult converted = RasterCast.convertBatch(
        List.of(Path.of("photo.png"), Path.of("app.ico")),
        options);

// 2. Export cropped square images with shape masks as multi-size .ico files
List<IconSourceSpec> icons = List.of(
        IconSourceSpec.autoCentered(Path.of("folder.png"), IconMaskSpec.of(IconMaskShape.SQUIRCLE)),
        IconSourceSpec.cropped(
                Path.of("banner.png"),
                new Rectangle(100, 0, 512, 512),
                IconMaskSpec.of(IconMaskShape.CIRCLE, 22, 8)));

IconExportResult icoResult = RasterCast.exportIconsAsIco(
        icons, Path.of("out"), ConflictPolicy.RENAME_UNIQUE, null, null);

// 3. Compile multiple icons into a single Windows .dll / .icl icon library
IconLibraryResult dllResult = RasterCast.buildIconLibrary(
        icons, Path.of("out/my-icons.dll"), null, null);
```

---

## Building, Packaging & Testing

Requires **JDK 11 or later** with **zero external dependencies**.

### With `javac` / `jar` / `java` (Windows PowerShell)

```powershell
# Compile library and package JAR
New-Item -ItemType Directory -Force -Path target\classes, target\test-classes | Out-Null
$mainSrc = Get-ChildItem -Path src\main\java -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName
javac --release 11 -d target\classes $mainSrc
jar --create --file target\rastercast-core-2.2.0.jar -C target\classes .

# Compile and run all core library tests against the packaged JAR
$testSrc = Get-ChildItem -Path src\test\java -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName
javac --release 11 -cp target\rastercast-core-2.2.0.jar -d target\test-classes $testSrc
java -cp "target\test-classes;target\rastercast-core-2.2.0.jar" com.tigjaw.rastercast.RasterCastCoreTestSuite
```

### With Maven

```bash
mvn package
```

---

## License

Licensed under the **MIT License** — see [LICENSE](LICENSE).
