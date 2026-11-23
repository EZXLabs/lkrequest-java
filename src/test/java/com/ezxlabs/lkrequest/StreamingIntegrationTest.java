package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end networked integration test for streaming sends; skipped by default, runs only when {@code -Dlkrequest.it.network=true}. */
class StreamingIntegrationTest {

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

    /** Streaming GET: 200, includes content-type, looped read accumulates a non-empty body, and reading again after EOF stays null (idempotent). */
    @Test
    void streamReadToEnd() throws Exception {
        try (StreamingResponse stream = session.get("https://example.com/").sendStreaming()) {
            assertEquals(200, stream.status());
            assertTrue(stream.firstHeader("content-type").isPresent());
            assertFalse(stream.headers().isEmpty());

            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] chunk;
            while ((chunk = stream.read()) != null) {
                body.write(chunk);
            }
            assertTrue(body.size() > 0);
            assertNull(stream.read());
        }
    }

    /** Request is single-use: sending again after sendStreaming throws IllegalStateException. */
    @Test
    void doubleSendStreamingRejected() {
        Request req = session.get("https://example.com/");
        try (StreamingResponse stream = req.sendStreaming()) {
            assertEquals(200, stream.status());
        }
        assertThrows(IllegalStateException.class, req::sendStreaming);
    }
}
