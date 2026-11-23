package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic tests for enum <-> native integer conversion; no native library required. */
class EnumMappingTest {

    /** LkErrorCode: every known code round-trips unchanged through fromCode. */
    @Test
    void errorCodeRoundTrip() {
        for (LkErrorCode value : LkErrorCode.values()) {
            assertEquals(value, LkErrorCode.fromCode(value.code()));
        }
    }

    /** LkErrorCode: any unknown integer value falls back to UNKNOWN. */
    @Test
    void errorCodeUnknownFallback() {
        assertEquals(LkErrorCode.UNKNOWN, LkErrorCode.fromCode(0));
        assertEquals(LkErrorCode.UNKNOWN, LkErrorCode.fromCode(-1));
        assertEquals(LkErrorCode.UNKNOWN, LkErrorCode.fromCode(9999));
    }

    /** LkPhase: every known value round-trips unchanged through fromCode. */
    @Test
    void phaseRoundTrip() {
        for (LkPhase value : LkPhase.values()) {
            assertEquals(value, LkPhase.fromCode(value.code()));
        }
    }

    /** LkPhase: unknown values fall back to NONE. */
    @Test
    void phaseUnknownFallback() {
        assertEquals(LkPhase.NONE, LkPhase.fromCode(-1));
        assertEquals(LkPhase.NONE, LkPhase.fromCode(9999));
    }

    /** HttpVersion: every known value round-trips unchanged through fromCode. */
    @Test
    void httpVersionRoundTrip() {
        for (HttpVersion value : HttpVersion.values()) {
            assertEquals(value, HttpVersion.fromCode(value.code()));
        }
    }

    /** HttpVersion: unknown values fall back to UNKNOWN, and typical code values are verified. */
    @Test
    void httpVersionUnknownFallbackAndCodes() {
        assertEquals(HttpVersion.UNKNOWN, HttpVersion.fromCode(1));
        assertEquals(HttpVersion.UNKNOWN, HttpVersion.fromCode(99));
        assertEquals(11, HttpVersion.HTTP_1_1.code());
        assertEquals(20, HttpVersion.HTTP_2.code());
        assertEquals(30, HttpVersion.HTTP_3.code());
    }

    /** LogLevel: every known value round-trips unchanged through fromCode, and code values are verified. */
    @Test
    void logLevelRoundTripAndCodes() {
        for (LogLevel value : LogLevel.values()) {
            assertEquals(value, LogLevel.fromCode(value.code()));
        }
        assertEquals(0, LogLevel.TRACE.code());
        assertEquals(4, LogLevel.ERROR.code());
    }

    /** LogLevel: unknown values fall back to INFO. */
    @Test
    void logLevelUnknownFallback() {
        assertEquals(LogLevel.INFO, LogLevel.fromCode(-1));
        assertEquals(LogLevel.INFO, LogLevel.fromCode(99));
    }

    /**
     * LogLevel: every constant's levelName() must land in the set the native string-based
     * initializer accepts, so renaming a constant can never silently break {@code lk_log_init}.
     */
    @Test
    void logLevelNamesAreAcceptedByNative() {
        // Mirrors parse_level() in lkrequest-ffi/src/logging.rs
        Set<String> accepted = Set.of("trace", "debug", "info", "warn", "warning", "error");
        for (LogLevel value : LogLevel.values()) {
            assertTrue(accepted.contains(value.levelName()),
                    "level name not accepted by the native side: " + value.levelName());
        }
        assertEquals("trace", LogLevel.TRACE.levelName());
        assertEquals("warn", LogLevel.WARN.levelName());
    }

    /** ProxyAuthHeader maps onto the two native lk_proxy_auth_header_t values. */
    @Test
    void proxyAuthHeaderCodes() {
        assertEquals(0, ProxyAuthHeader.PROXY_AUTHORIZATION.code());
        assertEquals(1, ProxyAuthHeader.AUTHORIZATION.code());
    }
}
