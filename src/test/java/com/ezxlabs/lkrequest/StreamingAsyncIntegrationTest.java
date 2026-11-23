package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end networked integration test for asynchronous streaming via {@code sendStreamingAsync}; skipped by default, runs only when {@code -Dlkrequest.it.network=true}. */
class StreamingAsyncIntegrationTest {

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

    /** Async streaming GET: the future completes with a StreamingResponse, status 200, looped reads accumulate non-empty data, and reading again after EOF still returns null. */
    @Test
    void sendStreamingAsyncReadToEnd() throws Exception {
        CompletableFuture<StreamingResponse> future =
                session.get("https://example.com/").sendStreamingAsync();
        try (StreamingResponse stream = future.get(30, TimeUnit.SECONDS)) {
            assertEquals(200, stream.status());

            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] chunk;
            while ((chunk = stream.read()) != null) {
                body.write(chunk);
            }
            assertTrue(body.size() > 0);
            assertNull(stream.read());
        }
    }

    /** Async streaming read: after obtaining the stream via sendStreaming, read chunk by chunk to EOF using readAsync, accumulating non-empty data, and reading again after EOF still returns null. */
    @Test
    void readAsyncToEnd() throws Exception {
        try (StreamingResponse stream = session.get("https://example.com/").sendStreaming()) {
            assertEquals(200, stream.status());

            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] chunk;
            while ((chunk = stream.readAsync().get(30, TimeUnit.SECONDS)) != null) {
                body.write(chunk);
            }
            assertTrue(body.size() > 0);
            assertNull(stream.readAsync().get(30, TimeUnit.SECONDS));
        }
    }

    /** Single-use Request: sending again after sendStreamingAsync synchronously throws IllegalStateException. */
    @Test
    void doubleSendStreamingAsyncRejected() throws Exception {
        Request req = session.get("https://example.com/");
        try (StreamingResponse stream = req.sendStreamingAsync().get(30, TimeUnit.SECONDS)) {
            assertEquals(200, stream.status());
        }
        assertThrows(IllegalStateException.class, req::sendStreamingAsync);
    }
}
