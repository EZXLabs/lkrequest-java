package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AttemptSummary}: decoding the summary JSON (pure logic), and the summary of real requests to a
 * {@link LoopbackHttpServer} through every way a request ends (offline; skips on libraries that predate summaries).
 */
class AttemptSummaryTest {

    private static final String SUMMARY_SYMBOL = "lk_response_copy_attempt_summary_json";

    /** Every field maps to its component; values chosen so that swapping any two fields changes the result. */
    @Test
    void decodesFullDocument() {
        AttemptSummary summary = AttemptSummary.fromJson("""
                {"schema_version":1,"started":true,
                 "effective_limits":{"extra_http_attempts":2,"extra_http_scope":"session",
                                     "connect_attempts":5,"connect_scope":"client"},
                 "http_submissions":7,"extra_http_submissions":3,"redirects":4,"recoveries":6,
                 "connect_initiations":1,"probe_suppressed_by_connect_limit":false,
                 "outcome":"failed","final":true,"denial_reason":"replay_denied"}""");
        AttemptSummary.EffectiveLimits limits = new AttemptSummary.EffectiveLimits(
                Optional.of(2L), Optional.of(AttemptLimit.Scope.SESSION),
                Optional.of(5L), Optional.of(AttemptLimit.Scope.CLIENT));
        assertEquals(new AttemptSummary(true, Optional.of(limits), 7, 3, 4, 6, 1, false,
                AttemptSummary.Outcome.FAILED, Optional.of(AttemptSummary.DenialReason.REPLAY_DENIED)), summary);
    }

    /** Absent limits and reasons are empty; names a newer library may add map to {@code UNKNOWN} instead of failing. */
    @Test
    void decodesSparseAndUnknownValues() {
        AttemptSummary summary = AttemptSummary.fromJson("""
                {"started":false,"effective_limits":null,"http_submissions":0,"extra_http_submissions":0,
                 "redirects":0,"recoveries":0,"connect_initiations":0,"probe_suppressed_by_connect_limit":true,
                 "outcome":"paused","final":false,"denial_reason":null}""");
        assertEquals(Optional.empty(), summary.effectiveLimits());
        assertEquals(Optional.empty(), summary.denialReason());
        assertTrue(summary.probeSuppressedByConnectLimit());
        assertEquals(AttemptSummary.Outcome.UNKNOWN, summary.outcome());

        AttemptSummary.EffectiveLimits limits = AttemptSummary.fromJson("""
                {"started":true,"effective_limits":{"extra_http_attempts":null,"extra_http_scope":null,
                 "connect_attempts":1,"connect_scope":"tenant"},"http_submissions":1,"extra_http_submissions":0,
                 "redirects":0,"recoveries":0,"connect_initiations":1,"probe_suppressed_by_connect_limit":false,
                 "outcome":"succeeded","denial_reason":"quota"}""").effectiveLimits().orElseThrow();
        assertEquals(Optional.empty(), limits.extraHttpAttempts());
        assertEquals(Optional.empty(), limits.extraHttpScope());
        assertEquals(Optional.of(AttemptLimit.Scope.UNKNOWN), limits.connectScope());
    }

    /** Every outcome and denial reason upstream defines maps to its own constant. */
    @Test
    void mapsEveryKnownName() {
        String[] outcomes = {"pending", "active", "succeeded", "failed", "cancelled"};
        for (int i = 0; i < outcomes.length; i++) {
            assertEquals(AttemptSummary.Outcome.values()[i], AttemptSummary.Outcome.fromWire(outcomes[i]));
        }
        String[] reasons = {"extra_http_limit", "connect_limit", "replay_denied", "body_unavailable",
                "protocol_owner_exhausted", "cancelled", "deadline", "missing_context", "invalid_configuration",
                "counter_exhausted"};
        for (int i = 0; i < reasons.length; i++) {
            assertEquals(AttemptSummary.DenialReason.values()[i], AttemptSummary.DenialReason.fromWire(reasons[i]));
        }
        assertEquals(AttemptLimit.Scope.CLIENT, AttemptLimit.Scope.fromWire("client"));
        assertEquals(AttemptLimit.Scope.SESSION, AttemptLimit.Scope.fromWire("session"));
        assertEquals(AttemptLimit.Scope.REQUEST, AttemptLimit.Scope.fromWire("request"));
    }

    /** A missing or mistyped required field means a binding/library mismatch and fails loudly. */
    @Test
    void rejectsUnexpectedJson() {
        assertThrows(IllegalStateException.class, () -> AttemptSummary.fromJson("{}"));
        assertThrows(IllegalStateException.class, () -> AttemptSummary.fromJson("""
                {"started":"yes","http_submissions":1,"extra_http_submissions":0,"redirects":0,"recoveries":0,
                 "connect_initiations":1,"probe_suppressed_by_connect_limit":false,"outcome":"succeeded"}"""));
        assertThrows(IllegalStateException.class, () -> AttemptSummary.fromJson("""
                {"started":true,"http_submissions":1.5,"extra_http_submissions":0,"redirects":0,"recoveries":0,
                 "connect_initiations":1,"probe_suppressed_by_connect_limit":false,"outcome":"succeeded"}"""));
    }

    /** Without {@link Request#attemptSummary(boolean)}, or after turning it off again, nothing is recorded. */
    @Test
    void summariesAreOffByDefault() throws Exception {
        NativeSupport.assumeSymbol(SUMMARY_SYMBOL);
        try (LoopbackHttpServer server = new LoopbackHttpServer();
             Client client = Client.createDefault();
             Session session = client.newSession()) {
            try (Response resp = session.get(server.url("/ok")).send()) {
                assertEquals(Optional.empty(), resp.attemptSummary());
            }
            try (Response resp = session.get(server.url("/ok")).attemptSummary(true).attemptSummary(false).send()) {
                assertEquals(Optional.empty(), resp.attemptSummary());
            }
            try (StreamingResponse resp = session.get(server.url("/ok")).sendStreaming()) {
                assertEquals(Optional.empty(), resp.attemptSummary());
            }
        }
        // A fresh client has no pooled connection to reuse, so a connect limit of zero fails the request
        try (LoopbackHttpServer server = new LoopbackHttpServer();
             Client client = Client.createDefault();
             Session session = client.newSession()) {
            LkException e = assertThrows(LkException.class,
                    () -> session.get(server.url("/ok")).connectAttemptLimit(0).send());
            assertEquals(Optional.empty(), e.attemptSummary());
        }
    }

    /**
     * Buffered, streaming and asynchronous requests each carry their own settled summary: one submission, or one per
     * hop when redirected. (Connections are not counted here: native does not pool an HTTP/1.1 connection again
     * after a streaming response, read to the end or not, so the request after one opens a new connection.)
     */
    @Test
    void everyExitCarriesTheSummary() throws Exception {
        NativeSupport.assumeSymbol(SUMMARY_SYMBOL);
        try (LoopbackHttpServer server = new LoopbackHttpServer();
             Client client = Client.createDefault();
             Session session = client.newSession()) {
            try (Response resp = session.get(server.url("/ok")).attemptSummary(true).send()) {
                AttemptSummary summary = resp.attemptSummary().orElseThrow();
                assertSucceeded(summary, 1, 0);
                assertEquals(1, summary.connectInitiations());
                assertTrue(summary.started());
                assertFalse(summary.probeSuppressedByConnectLimit());
                assertEquals(new AttemptSummary.EffectiveLimits(Optional.empty(), Optional.empty(),
                        Optional.empty(), Optional.empty()), summary.effectiveLimits().orElseThrow());
            }
            try (Response resp = session.get(server.url("/redirect")).attemptSummary(true).send()) {
                assertEquals(server.url("/ok"), resp.url());
                assertSucceeded(resp.attemptSummary().orElseThrow(), 2, 1);
            }
            try (StreamingResponse resp = session.get(server.url("/ok")).attemptSummary(true).sendStreaming()) {
                assertSucceeded(resp.attemptSummary().orElseThrow(), 1, 0);
                drain(resp);
                assertSucceeded(resp.attemptSummary().orElseThrow(), 1, 0);
            }
            try (Response resp = session.get(server.url("/ok")).attemptSummary(true).sendAsync()
                    .get(10, TimeUnit.SECONDS)) {
                assertSucceeded(resp.attemptSummary().orElseThrow(), 1, 0);
            }
            try (StreamingResponse resp = session.get(server.url("/ok")).attemptSummary(true).sendStreamingAsync()
                    .get(10, TimeUnit.SECONDS)) {
                assertSucceeded(resp.attemptSummary().orElseThrow(), 1, 0);
                drain(resp);
            }
        }
    }

    /** Requests after the first reuse its pooled connection, which their summaries count as no connection started. */
    @Test
    void reusedConnectionsStartNone() throws Exception {
        NativeSupport.assumeSymbol(SUMMARY_SYMBOL);
        try (LoopbackHttpServer server = new LoopbackHttpServer();
             Client client = Client.createDefault();
             Session session = client.newSession()) {
            for (long expected : new long[]{1, 0, 0}) {
                try (Response resp = session.get(server.url("/ok")).attemptSummary(true).send()) {
                    assertEquals(expected, resp.attemptSummary().orElseThrow().connectInitiations());
                }
            }
            assertEquals(1, server.connections());
        }
    }

    /** Reads a stream to its end, so that its connection can go back to the pool. */
    private static void drain(StreamingResponse stream) {
        while (stream.read() != null) {
            // Discard the body
        }
    }

    /** Checks a successful request's submissions and followed redirects, with no resend and no denial. */
    private static void assertSucceeded(AttemptSummary summary, long submissions, long redirects) {
        assertEquals(AttemptSummary.Outcome.SUCCEEDED, summary.outcome(), summary::toString);
        assertEquals(submissions, summary.httpSubmissions(), summary::toString);
        assertEquals(redirects, summary.redirects(), summary::toString);
        assertEquals(0, summary.extraHttpSubmissions(), summary::toString);
        assertEquals(Optional.empty(), summary.denialReason(), summary::toString);
    }
}
