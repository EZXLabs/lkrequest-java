package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pure-logic tests for LkException's structured fields and message format. */
class LkExceptionTest {

    /** The raw integer value maps correctly to the enum while the original errorCodeValue is retained. */
    @Test
    void mapsCodeAndPhase() {
        LkException ex = new LkException("boom",
                LkErrorCode.TIMEOUT.code(), LkPhase.TCP_CONNECT.code(), true, 504, "{\"k\":1}");
        assertEquals(LkErrorCode.TIMEOUT, ex.errorCode());
        assertEquals(LkErrorCode.TIMEOUT.code(), ex.errorCodeValue());
        assertEquals(LkPhase.TCP_CONNECT, ex.phase());
        assertTrue(ex.isRetryable());
    }

    /** New error code not covered by the enum: errorCode falls back to UNKNOWN, errorCodeValue keeps the original value. */
    @Test
    void keepsRawValueForUnknownCode() {
        LkException ex = new LkException("future", 9999, 0, false, -1, null);
        assertEquals(LkErrorCode.UNKNOWN, ex.errorCode());
        assertEquals(9999, ex.errorCodeValue());
    }

    /** httpStatus: negative values are treated as absent, >=0 as present (including the boundary 0). */
    @Test
    void httpStatusOptional() {
        assertEquals(Optional.empty(),
                new LkException("m", 1, 0, false, -1, null).httpStatus());
        assertEquals(Optional.of(404),
                new LkException("m", 1, 0, false, 404, null).httpStatus());
        assertEquals(Optional.of(0),
                new LkException("m", 1, 0, false, 0, null).httpStatus());
    }

    /** diagnostics: null maps to an empty Optional, a JSON object to its record (unknown fields are ignored). */
    @Test
    void diagnosticsOptional() {
        assertEquals(Optional.empty(),
                new LkException("m", 1, 0, false, -1, null).diagnostics());
        RequestDiagnostics diag = new LkException("m", 1, 0, false, -1,
                "{\"total_ms\":5,\"protocol\":\"h2\",\"a\":1}").diagnostics().orElseThrow();
        assertEquals(Optional.of(Duration.ofMillis(5)), diag.total());
        assertEquals(Optional.of("h2"), diag.protocol());
        assertEquals(Optional.empty(), diag.dns());
    }

    /**
     * presetError reads the {@code preset_error} object of the diagnostics, as native writes it for a rejected bundle,
     * and is empty without one; the rest of such a document still decodes as diagnostics.
     */
    @Test
    void presetErrorFromDiagnostics() {
        String json = "{\"schema_version\":1,\"dns_ms\":null,\"total_ms\":null,\"trust_anchor\":null,"
                + "\"preset_error\":{\"code\":\"unknown_field\",\"path\":\"/runtime/bogus\",\"message\":\"unknown field\"}}";
        LkException ex = new LkException("UnknownField at /runtime/bogus: unknown field",
                LkErrorCode.INVALID_CONFIG.code(), 0, false, -1, json);
        assertEquals(Optional.of(new LkException.PresetError("unknown_field", "/runtime/bogus", "unknown field")),
                ex.presetError());
        assertEquals(Optional.empty(), ex.diagnostics().orElseThrow().total());
        assertEquals(Optional.empty(), new LkException("m", 1, 0, false, -1, null).presetError());
        assertEquals(Optional.empty(), new LkException("m", 1, 0, false, -1, "{\"total_ms\":3}").presetError());
        assertThrows(IllegalStateException.class, () -> new LkException("m", 1, 0, false, -1,
                "{\"preset_error\":{\"code\":\"io\",\"path\":\"/\"}}").presetError());
    }

    /** attemptSummary decodes the summary JSON it was given and is empty without one (the six-argument constructor). */
    @Test
    void attemptSummaryOptional() {
        assertEquals(Optional.empty(), new LkException("m", 1, 0, false, -1, null).attemptSummary());
        String summary = "{\"started\":true,\"effective_limits\":null,\"http_submissions\":1,\"extra_http_submissions\":0,"
                + "\"redirects\":0,\"recoveries\":0,\"connect_initiations\":0,\"probe_suppressed_by_connect_limit\":false,"
                + "\"outcome\":\"failed\",\"final\":true,\"denial_reason\":\"connect_limit\"}";
        AttemptSummary decoded = new LkException("m", 7, 0, false, -1, null, summary).attemptSummary().orElseThrow();
        assertEquals(AttemptSummary.Outcome.FAILED, decoded.outcome());
        assertEquals(Optional.of(AttemptSummary.DenialReason.CONNECT_LIMIT), decoded.denialReason());
    }

    /** getMessage has the form [CODE/PHASE] + the original message. */
    @Test
    void messageFormat() {
        LkException ex = new LkException("connect failed",
                LkErrorCode.CONNECTION.code(), LkPhase.TCP_CONNECT.code(), true, -1, null);
        assertEquals("[CONNECTION/TCP_CONNECT] connect failed", ex.getMessage());
    }
}
