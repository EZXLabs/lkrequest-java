package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Attempt limits on {@link ClientBuilder}, {@link SessionBuilder} and {@link Request}: inheritance, rejection of a
 * relaxed limit, and enforcement against a {@link LoopbackHttpServer}, ported from upstream's FFI attempt tests and
 * read through {@link AttemptSummary}. Offline; skips on libraries that predate attempt limits.
 */
class AttemptLimitTest {

    private static final AttemptLimit UNSET = new AttemptLimit(Optional.empty(), Optional.empty(), Optional.empty());

    /** Skips on libraries that predate attempt limits. */
    @BeforeEach
    void requireAttemptLimits() {
        NativeSupport.assumeSymbol("lk_client_builder_set_extra_http_attempt_limit");
    }

    /**
     * Each level reports what it sets and what is in force: an unset level inherits its parent, setting the parent's
     * own value keeps the parent's scope, and clearing a request's limit inherits the session's again.
     */
    @Test
    void limitsInheritAndReportTheirScope() {
        ClientBuilder builder = Client.builder();
        assertEquals(UNSET, builder.extraHttpAttemptLimit());
        assertEquals(UNSET, builder.connectAttemptLimit());
        builder.extraHttpAttemptLimit(3).connectAttemptLimit(5).clearConnectAttemptLimit().connectAttemptLimit(4);
        assertEquals(limit(3L, 3L, AttemptLimit.Scope.CLIENT), builder.extraHttpAttemptLimit());

        try (Client client = builder.build()) {
            assertEquals(limit(3L, 3L, AttemptLimit.Scope.CLIENT), client.extraHttpAttemptLimit());
            assertEquals(limit(4L, 4L, AttemptLimit.Scope.CLIENT), client.connectAttemptLimit());

            SessionBuilder sessionBuilder = new SessionBuilder(client);
            assertEquals(limit(null, 3L, AttemptLimit.Scope.CLIENT), sessionBuilder.extraHttpAttemptLimit());
            sessionBuilder.extraHttpAttemptLimit(3);
            assertEquals(limit(3L, 3L, AttemptLimit.Scope.CLIENT), sessionBuilder.extraHttpAttemptLimit());
            sessionBuilder.extraHttpAttemptLimit(2).connectAttemptLimit(1).clearConnectAttemptLimit();
            assertEquals(limit(null, 4L, AttemptLimit.Scope.CLIENT), sessionBuilder.connectAttemptLimit());

            try (Session session = sessionBuilder.build();
                 Request request = session.get("http://127.0.0.1:9/")) {
                assertEquals(limit(2L, 2L, AttemptLimit.Scope.SESSION), session.extraHttpAttemptLimit());
                assertEquals(limit(null, 4L, AttemptLimit.Scope.CLIENT), session.connectAttemptLimit());

                request.extraHttpAttemptLimit(1).connectAttemptLimit(0);
                assertEquals(limit(1L, 1L, AttemptLimit.Scope.REQUEST), request.extraHttpAttemptLimit());
                assertEquals(limit(0L, 0L, AttemptLimit.Scope.REQUEST), request.connectAttemptLimit());
                request.clearExtraHttpAttemptLimit();
                assertEquals(limit(null, 2L, AttemptLimit.Scope.SESSION), request.extraHttpAttemptLimit());
                request.clearConnectAttemptLimit();
                assertEquals(limit(null, 4L, AttemptLimit.Scope.CLIENT), request.connectAttemptLimit());
            }
        }
    }

    /**
     * A session or request may not relax what it inherits: the setter throws {@link LkErrorCode#INVALID_CONFIG} and
     * keeps the previous value. Zero and {@link Long#MAX_VALUE} are both finite; a negative limit never reaches native.
     */
    @Test
    void childrenCannotRelaxTheirParent() {
        try (Client client = Client.builder().extraHttpAttemptLimit(3).connectAttemptLimit(Long.MAX_VALUE).build()) {
            assertEquals(limit(Long.MAX_VALUE, Long.MAX_VALUE, AttemptLimit.Scope.CLIENT), client.connectAttemptLimit());
            SessionBuilder sessionBuilder = new SessionBuilder(client).extraHttpAttemptLimit(2);
            assertInvalidConfig(() -> sessionBuilder.extraHttpAttemptLimit(4));
            assertEquals(limit(2L, 2L, AttemptLimit.Scope.SESSION), sessionBuilder.extraHttpAttemptLimit());

            try (Session session = sessionBuilder.build();
                 Request request = session.get("http://127.0.0.1:9/").extraHttpAttemptLimit(0)) {
                assertInvalidConfig(() -> request.extraHttpAttemptLimit(3));
                assertEquals(limit(0L, 0L, AttemptLimit.Scope.REQUEST), request.extraHttpAttemptLimit());
                assertThrows(IllegalArgumentException.class, () -> request.connectAttemptLimit(-1));
                assertEquals(limit(null, Long.MAX_VALUE, AttemptLimit.Scope.CLIENT), request.connectAttemptLimit());
            }
        }
        assertThrows(IllegalArgumentException.class, () -> Client.builder().extraHttpAttemptLimit(-1));
    }

    /**
     * A connect limit of zero fails a request that needs a new connection with
     * {@link LkErrorCode#RESOURCE_LIMIT_EXCEEDED} before anything reaches the server, and the summary says why.
     */
    @Test
    void zeroConnectLimitStartsNoConnection() throws Exception {
        try (LoopbackHttpServer server = new LoopbackHttpServer();
             Client client = Client.createDefault();
             Session session = client.newSession()) {
            LkException e = assertThrows(LkException.class,
                    () -> session.get(server.url("/ok")).connectAttemptLimit(0).attemptSummary(true).send());
            assertEquals(LkErrorCode.RESOURCE_LIMIT_EXCEEDED, e.errorCode(), e::getMessage);
            assertEquals(0, server.connections());

            AttemptSummary summary = e.attemptSummary().orElseThrow();
            assertEquals(AttemptSummary.Outcome.FAILED, summary.outcome());
            assertEquals(Optional.of(AttemptSummary.DenialReason.CONNECT_LIMIT), summary.denialReason());
            assertEquals(0, summary.connectInitiations());
            AttemptSummary.EffectiveLimits limits = summary.effectiveLimits().orElseThrow();
            assertEquals(Optional.of(0L), limits.connectAttempts());
            assertEquals(Optional.of(AttemptLimit.Scope.REQUEST), limits.connectScope());
            assertEquals(Optional.empty(), limits.extraHttpAttempts());
        }
    }

    /** A connect limit of zero still lets a request reuse a pooled connection, which starts none. */
    @Test
    void zeroConnectLimitReusesPooledConnections() throws Exception {
        try (LoopbackHttpServer server = new LoopbackHttpServer();
             Client client = Client.createDefault();
             Session session = client.newSession()) {
            try (Response first = session.get(server.url("/ok")).send()) {
                assertEquals(200, first.status());
            }
            try (Response reused = session.get(server.url("/ok")).connectAttemptLimit(0).attemptSummary(true).send()) {
                assertEquals(200, reused.status());
                assertEquals(0, reused.attemptSummary().orElseThrow().connectInitiations());
            }
            assertEquals(1, server.connections());
        }
    }

    /**
     * A request whose pooled connection closes before the answer fails unless {@link ClientBuilder#retryOnConnectionClose}
     * allows sending it again on a new connection, which the extra HTTP attempt limit can still forbid.
     */
    @Test
    void resendsNeedPermissionAndRespectTheExtraLimit() throws Exception {
        try (LoopbackHttpServer server = new LoopbackHttpServer();
             Client client = Client.createDefault();
             Session session = client.newSession()) {
            LkException e = assertThrows(LkException.class, () -> sendOnReusedConnection(server, session, Long.MIN_VALUE));
            AttemptSummary refused = e.attemptSummary().orElseThrow();
            assertEquals(AttemptSummary.Outcome.FAILED, refused.outcome());
            assertEquals(0, refused.extraHttpSubmissions());
            assertEquals(1, server.connections(), "no new connection without retryOnConnectionClose");
        }

        try (LoopbackHttpServer server = new LoopbackHttpServer();
             Client client = Client.builder().retryOnConnectionClose(true).build();
             Session session = client.newSession()) {
            try (Response resp = sendOnReusedConnection(server, session, Long.MIN_VALUE)) {
                assertEquals(200, resp.status());
                AttemptSummary resent = resp.attemptSummary().orElseThrow();
                assertEquals(AttemptSummary.Outcome.SUCCEEDED, resent.outcome());
                assertEquals(2, resent.httpSubmissions());
                assertEquals(1, resent.extraHttpSubmissions());
                assertEquals(1, resent.recoveries());
                assertEquals(1, resent.connectInitiations());
                assertEquals(Optional.empty(), resent.denialReason());
            }
            assertEquals(2, server.connections());

            LkException capped = assertThrows(LkException.class, () -> sendOnReusedConnection(server, session, 0));
            assertEquals(Optional.of(AttemptSummary.DenialReason.EXTRA_HTTP_LIMIT),
                    capped.attemptSummary().orElseThrow().denialReason());
        }
    }

    /**
     * Opens a pooled connection with {@code /ok}, then sends {@code /drop-reused} on it with a summary, and with the
     * given extra HTTP attempt limit unless it is {@link Long#MIN_VALUE}.
     */
    private static Response sendOnReusedConnection(LoopbackHttpServer server, Session session, long extraLimit) {
        try (Response first = session.get(server.url("/ok")).send()) {
            assertEquals(200, first.status());
        }
        Request request = session.get(server.url("/drop-reused")).attemptSummary(true);
        if (extraLimit != Long.MIN_VALUE) {
            request.extraHttpAttemptLimit(extraLimit);
        }
        return request.send();
    }

    /** Checks that {@code call} throws {@link LkErrorCode#INVALID_CONFIG}. */
    private static void assertInvalidConfig(Runnable call) {
        LkException e = assertThrows(LkException.class, call::run);
        assertEquals(LkErrorCode.INVALID_CONFIG, e.errorCode(), e::getMessage);
    }

    /** An {@link AttemptLimit}; a {@code null} value is absent. */
    private static AttemptLimit limit(Long configured, Long effective, AttemptLimit.Scope scope) {
        return new AttemptLimit(Optional.ofNullable(configured), Optional.ofNullable(effective), Optional.of(scope));
    }
}
