package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end networked integration tests for async sending; skipped by default, run only when {@code -Dlkrequest.it.network=true}. */
class HttpAsyncIntegrationTest {

    private Client client;
    private Session session;

    @BeforeEach
    void setUp() {
        NativeSupport.assumeNetwork();
        client = Client.createDefault();
        session = client.newSession();
    }

    @AfterEach
    void tearDown() {
        if (session != null) {
            session.close();
        }
        if (client != null) {
            client.close();
        }
    }

    /** Async GET: the future completes within 30s, status 200, non-empty response body. */
    @Test
    void sendAsyncGet() throws Exception {
        try (Response resp = session.get("https://example.com/").sendAsync()
                .get(30, TimeUnit.SECONDS)) {
            assertEquals(200, resp.status());
            assertTrue(resp.body().length > 0);
        }
    }

    /** A connection failure (unresolvable domain) propagates through the future as an {@link LkException}. */
    @Test
    void sendAsyncErrorPropagates() {
        CompletableFuture<Response> future =
                session.get("https://nonexistent-host.invalid/").sendAsync();
        ExecutionException ex = assertThrows(ExecutionException.class,
                () -> future.get(30, TimeUnit.SECONDS));
        assertInstanceOf(LkException.class, ex.getCause());
    }

    /** Single-use Request: sending again after sendAsync throws IllegalStateException. */
    @Test
    void doubleSendAsyncRejected() throws Exception {
        Request req = session.get("https://example.com/");
        try (Response resp = req.sendAsync().get(30, TimeUnit.SECONDS)) {
            assertEquals(200, resp.status());
        }
        assertThrows(IllegalStateException.class, req::sendAsync);
    }

    /** Cancellation propagation: cancel immediately after submitting; the future enters the cancelled state and get throws CancellationException. */
    @Test
    void cancelPropagates() {
        CompletableFuture<Response> future =
                session.get("https://example.com/").sendAsync();
        assertTrue(future.cancel(true));
        assertTrue(future.isCancelled());
        assertThrows(CancellationException.class, future::get);
    }

    /** Async preconnect: the future completes within 30s with no return value (completion value is {@code null}). */
    @Test
    void preconnectAsyncCompletes() throws Exception {
        assertNull(session.preconnectAsync("https://example.com/").get(30, TimeUnit.SECONDS));
    }
}
