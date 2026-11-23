package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Assumptions;

import java.lang.foreign.SymbolLookup;
import java.lang.module.ModuleDescriptor.Version;

/**
 * Native test gating helper: attempts to load the native library once per process and uses JUnit
 * Assumptions to decide whether to skip based on the outcome.
 *
 * <p>When no library is specified via {@code -Dlkrequest.library.path}, a load failure is expected,
 * and the related tests are marked as skipped rather than failed, so that {@code mvn test} still
 * stays fully green in a pure-logic environment.
 */
final class NativeSupport {

    private static final boolean LOADED;
    private static final Throwable CAUSE;

    static {
        boolean ok;
        Throwable cause = null;
        try {
            LkRequest.init();
            ok = true;
        } catch (Throwable t) {
            ok = false;
            cause = t;
        }
        LOADED = ok;
        CAUSE = cause;
    }

    private NativeSupport() {
    }

    /** Aborts (skips) the current test when the native library is unavailable. */
    static void assumeNativeLoaded() {
        Assumptions.assumeTrue(LOADED,
                () -> "native library not loaded, skipping (run with -Dlkrequest.library.path=<absolute dylib path>)"
                        + (CAUSE == null ? "" : ": " + CAUSE));
    }

    /** Whether the loaded native library exports {@code symbol}; {@code false} when no library is loaded. */
    static boolean hasSymbol(String symbol) {
        return LOADED && SymbolLookup.loaderLookup().find(symbol).isPresent();
    }

    /**
     * Skips the current test when the loaded library predates {@code symbol}, e.g. when CI overlays the libraries of
     * an older upstream release.
     */
    static void assumeSymbol(String symbol) {
        assumeNativeLoaded();
        Assumptions.assumeTrue(hasSymbol(symbol),
                () -> "native library does not export " + symbol + ", skipping (needs a newer lkrequest-ffi)");
    }

    /**
     * Skips the current test when the loaded library is older than {@code version} (for example {@code "0.2.4"}), for
     * upstream behaviour changes that add no symbol to probe.
     */
    static void assumeLibraryAtLeast(String version) {
        assumeNativeLoaded();
        // libraryVersion() reads like "lkrequest-ffi/0.2.4"
        String actual = LkRequest.libraryVersion();
        String number = actual.substring(actual.lastIndexOf('/') + 1);
        Assumptions.assumeTrue(Version.parse(number).compareTo(Version.parse(version)) >= 0,
                () -> "native library " + actual + " predates " + version + ", skipping");
    }

    /** Runs only when native is available and networking is explicitly enabled, otherwise skips. */
    static void assumeNetwork() {
        assumeNativeLoaded();
        Assumptions.assumeTrue(Boolean.getBoolean("lkrequest.it.network"),
                "networked integration tests not enabled, skipping (enable with -Dlkrequest.it.network=true)");
    }
}
