package com.tigjaw.rastercast;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Offline test runner executing all RasterCast Core library unit and integration tests.
 * Exits with status code {@code 0} when all test suites pass, or {@code 1} if any failure occurs.
 */
public final class RasterCastCoreTestSuite {

    private RasterCastCoreTestSuite() {
    }

    public static void main(String[] args) {
        Map<String, TestAssert.ThrowingRunnable> suites = new LinkedHashMap<>();
        suites.put("ImageFormatTest", () -> new ImageFormatTest().runAll());
        suites.put("ImageProcessorTest", () -> new ImageProcessorTest().runAll());
        suites.put("IcoFrameDecoderTest", () -> new IcoFrameDecoderTest().runAll());
        suites.put("RasterCastConversionTest", () -> new RasterCastConversionTest().runAll());
        suites.put("IconMipmapTest", () -> new IconMipmapTest().runAll());
        suites.put("IconLibraryWriterTest", () -> new IconLibraryWriterTest().runAll());
        suites.put("PeResourceReaderTest", () -> new PeResourceReaderTest().runAll());

        int passed = 0;
        int failed = 0;

        System.out.println("=== RasterCast Core Automated Test Suite ===");
        for (Map.Entry<String, TestAssert.ThrowingRunnable> entry : suites.entrySet()) {
            String name = entry.getKey();
            long startMs = System.currentTimeMillis();
            try {
                entry.getValue().run();
                long elapsedMs = System.currentTimeMillis() - startMs;
                System.out.println("[PASS] " + name + " (" + elapsedMs + " ms)");
                passed++;
            } catch (Throwable error) {
                long elapsedMs = System.currentTimeMillis() - startMs;
                System.err.println("[FAIL] " + name + " (" + elapsedMs + " ms): " + error);
                error.printStackTrace(System.err);
                failed++;
            }
        }

        System.out.println("============================================");
        System.out.println("Summary: " + passed + " passed, " + failed + " failed, " + suites.size() + " total");
        System.exit(failed == 0 ? 0 : 1);
    }
}
