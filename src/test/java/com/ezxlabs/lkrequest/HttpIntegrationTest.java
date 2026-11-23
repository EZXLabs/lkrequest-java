package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end networked integration tests; skipped by default, run only when {@code -Dlkrequest.it.network=true}. */
class HttpIntegrationTest {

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

    /** Synchronous GET: 200, has a negotiated version, non-empty body, includes content-type, and a non-empty header set. */
    @Test
    void syncGet() {
        try (Response resp = session.get("https://example.com").send()) {
            assertEquals(200, resp.status());
            assertNotNull(resp.negotiatedVersion());
            assertTrue(resp.body().length > 0);
            assertFalse(resp.text().isEmpty());
            assertTrue(resp.firstHeader("content-type").isPresent());
            assertFalse(resp.headers().isEmpty());
        }
    }

    /** Synchronous POST JSON: httpbin echoes back the fields from the request body. */
    @Test
    void syncPostJson() {
        try (Response resp = session.post("https://postman-echo.com/post")
                .json("{\"hello\":\"zero\"}").send()) {
            assertEquals(200, resp.status());
            assertTrue(resp.text().contains("hello"));
        }
    }

    /** Request is single-use: calling send again after a send throws IllegalStateException. */
    @Test
    void doubleSendRejected() {
        Request req = session.get("https://example.com/");
        try (Response resp = req.send()) {
            assertEquals(200, resp.status());
        }
        assertThrows(IllegalStateException.class, req::send);
    }

    /** 4xx status: errorForStatus throws LkException(STATUS) carrying httpStatus=404. */
    @Test
    void errorForStatusOn404() {
        try (Response resp = session.get("https://example.com/nonexistent-xyz").send()) {
            assertEquals(404, resp.status());
            LkException ex = assertThrows(LkException.class, resp::errorForStatus);
            assertEquals(LkErrorCode.STATUS, ex.errorCode());
            assertEquals(Optional.of(404), ex.httpStatus());
        }
    }
}
