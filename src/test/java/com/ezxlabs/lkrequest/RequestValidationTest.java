package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Native-side request-argument validation tests: invalid methods / header names are rejected locally, no network required. */
class RequestValidationTest {

    private Client client;
    private Session session;

    @BeforeEach
    void setUp() {
        NativeSupport.assumeNativeLoaded();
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

    /** An invalid HTTP method (containing a space) is rejected by native validation when the request is built. */
    @Test
    void invalidMethodRejected() {
        LkException ex = assertThrows(LkException.class,
                () -> session.request("BAD METHOD", "https://example.com/"));
        assertEquals(LkErrorCode.INVALID_ARGUMENT, ex.errorCode());
    }

    /** An invalid header name (containing a space) is rejected at add_header time. */
    @Test
    void invalidHeaderNameRejected() {
        try (Request req = session.get("https://example.com/")) {
            LkException ex = assertThrows(LkException.class, () -> req.header("Bad Name", "v"));
            assertEquals(LkErrorCode.INVALID_ARGUMENT, ex.errorCode());
        }
    }
}
