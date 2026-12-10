package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeLoader;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;

/**
 * Library-level entry point for lkrequest-java: handles native library loading, ABI version checking, and basic info queries.
 */
public final class LkRequest {

    /** The FFI ABI version these bindings were generated against (Rust-side {@code LKREQUEST_FFI_ABI_VERSION}). */
    public static final int EXPECTED_ABI_VERSION = 1;

    private LkRequest() {
    }

    /**
     * Loads the native library and validates its ABI version; idempotent. Recommended to call once at program startup.
     *
     * @throws IllegalStateException if the native library's ABI version does not match the bindings
     */
    public static void init() {
        NativeLoader.ensureLoaded();
        int actual = LkFfi.lk_abi_version();
        if (actual != EXPECTED_ABI_VERSION) {
            throw new IllegalStateException(
                    "lkrequest ABI version mismatch: bindings expect " + EXPECTED_ABI_VERSION
                            + ", native library reports " + actual + ". Please use a native library that matches the bindings.");
        }
    }

    /** Returns the FFI ABI version number reported by the native library. */
    public static int abiVersion() {
        NativeLoader.ensureLoaded();
        return LkFfi.lk_abi_version();
    }

    /** Returns the native library's version string (e.g. {@code "0.1.0"}). */
    public static String libraryVersion() {
        NativeLoader.ensureLoaded();
        MemorySegment ptr = LkFfi.lk_library_version();
        // The return value is a pointer to a static NUL-terminated C string; reinterpret it to a readable length, then decode as UTF-8
        return ptr.reinterpret(Long.MAX_VALUE).getString(0);
    }

    /**
     * Queries whether the native library supports a given capability. Common names: {@code "sync"}/{@code "async"}/{@code "streaming"}/
     * {@code "multipart"}/{@code "proxy-pool"}/{@code "session-pool"}/{@code "dns"}/
     * {@code "dns-custom-resolver"}/{@code "socks5-udp-probe"}/{@code "logging"}/
     * {@code "logging-callback"}/{@code "diagnostics"}/{@code "preset-discovery"}/
     * {@code "session-resumption"}/{@code "quic-connect-timeout"}/{@code "quic-profile-json"}/
     * {@code "http3"}; since native 0.3.0 also {@code "tls-profile-json"}/{@code "h2-profile-json"}/
     * {@code "quic-tls-profile-json"}/{@code "preset-bundle-v2"}/{@code "tls-session-cache"}/
     * {@code "read-idle-timeout"}/{@code "optional-total-timeout"}/{@code "optional-phase-timeouts"}/
     * {@code "extra-http-attempt-limit"}/{@code "connect-attempt-limit"}/{@code "attempt-summary"}; since native
     * 0.3.1 also {@code "tls-profile-extraction"}.
     * Any unknown name returns {@code false}.
     */
    public static boolean featureSupported(String name) {
        Objects.requireNonNull(name, "name");
        NativeLoader.ensureLoaded();
        try (Arena arena = Arena.ofConfined()) {
            return LkFfi.lk_feature_supported(Ffi.cString(arena, name));
        }
    }
}
