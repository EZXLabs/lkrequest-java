package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Native tests for handle lifecycle: creation, idempotent close, and use-after-close (no network). */
class NativeLifecycleTest {

    @BeforeEach
    void requireNative() {
        NativeSupport.assumeNativeLoaded();
    }

    /** Client/Session are created successfully and start out not closed. */
    @Test
    void createAndClose() {
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            assertFalse(client.isClosed());
            assertFalse(session.isClosed());
        }
    }

    /** close() is idempotent: closing repeatedly does not throw. */
    @Test
    void closeIsIdempotent() {
        Client client = Client.createDefault();
        client.close();
        assertTrue(client.isClosed());
        assertDoesNotThrow(client::close);
    }

    /** Using a handle after close throws IllegalStateException (use-after-free protection). */
    @Test
    void useAfterCloseThrows() {
        try (Client client = Client.createDefault()) {
            Session session = client.newSession();
            session.close();
            assertTrue(session.isClosed());
            assertThrows(IllegalStateException.class, () -> session.get("https://example.com/"));
        }
    }
}
