package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end networked integration test for the SessionPool; skipped by default, runs only with {@code -Dlkrequest.it.network=true}. */
class SessionPoolIntegrationTest {

    private Client client;
    private SessionPool pool;

    @BeforeEach
    void setUp() {
        NativeSupport.assumeNetwork();
        client = Client.createDefault();
        pool = new SessionPoolBuilder(client).maxSessions(2).build();
    }

    @AfterEach
    void tearDown() {
        if (pool != null) {
            pool.close();
        }
        if (client != null) {
            client.close();
        }
    }

    /** Acquire a session, create a request, send it: status 200, non-empty body, and stats.max reflects the configured upper limit. */
    @Test
    void acquireRequestSendReturns200() {
        assertEquals(2, pool.stats().max());
        try (SessionPoolGuard guard = pool.acquire();
             Response resp = guard.requestNew("GET", "https://example.com/").send()) {
            assertEquals(200, resp.status());
            assertTrue(resp.body().length > 0);
        }
    }

    /** A request's lifecycle is independent of the guard: close the guard to return the session first, then sending the already-created request still yields 200. */
    @Test
    void requestOutlivesGuard() {
        Request req;
        try (SessionPoolGuard guard = pool.acquire()) {
            req = guard.requestNew("GET", "https://example.com/");
        }
        try (Response resp = req.send()) {
            assertEquals(200, resp.status());
        }
    }

    /** acquireFresh marks the old guard bad and acquires a new one: the new guard is usable, while the old guard is not consumed and still closes itself. */
    @Test
    void acquireFreshGivesUsableGuard() {
        try (SessionPoolGuard bad = pool.acquire();
             SessionPoolGuard fresh = pool.acquireFresh(bad)) {
            assertNotNull(fresh);
            try (Response resp = fresh.requestNew("GET", "https://example.com/").send()) {
                assertEquals(200, resp.status());
            }
        }
    }

    /** Asynchronous acquire: the future from acquireAsync yields a usable guard, and sending a newly created request returns 200. */
    @Test
    void acquireAsyncGivesUsableGuard() throws Exception {
        try (SessionPoolGuard guard = pool.acquireAsync().get(30, TimeUnit.SECONDS);
             Response resp = guard.requestNew("GET", "https://example.com/").send()) {
            assertEquals(200, resp.status());
            assertTrue(resp.body().length > 0);
        }
    }

    /** markBad does not consume the guard: after being marked bad the guard still closes normally, and stats remain readable with capacity unchanged. */
    @Test
    void markBadDoesNotConsumeGuard() {
        try (SessionPoolGuard guard = pool.acquire()) {
            pool.markBad(guard);
        }
        assertEquals(2, pool.stats().max());
    }

    /** A session marked bad is discarded when its guard closes, while a healthy one returns to the idle pool (upstream 0.2.4). */
    @Test
    void markedBadSessionIsDiscarded() {
        NativeSupport.assumeLibraryAtLeast("0.2.4");
        try (SessionPoolGuard guard = pool.acquire()) {
            pool.markBad(guard);
        }
        assertEquals(0, pool.stats().idle());
        try (SessionPoolGuard guard = pool.acquire()) {
            assertNotNull(guard);
        }
        assertEquals(1, pool.stats().idle());
    }
}
