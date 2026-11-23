package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Session connection pool stats / clear tests. */
class ConnectionPoolStatsTest {

    /** A new session reports non-negative counts and an unlimited cap, clear does not throw, and stats remain readable after clearing. */
    @Test
    void statsAndClear() {
        NativeSupport.assumeNativeLoaded();
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {
            Session.ConnPoolStats s = session.connectionPoolStats();
            assertTrue(s.h2() >= 0);
            assertTrue(s.h1() >= 0);
            assertTrue(s.total() >= 0);
            assertEquals(-1, s.max(), "a session without an explicit cap reports SIZE_MAX (unlimited) as -1");

            session.clearConnectionPool();
            assertTrue(session.connectionPoolStats().total() >= 0);
        }
    }

    /** An explicit connection cap is reported as-is. */
    @Test
    void explicitCapReported() {
        NativeSupport.assumeNativeLoaded();
        try (Client client = Client.createDefault();
             Session session = new SessionBuilder(client).maxConnections(5).build()) {
            assertEquals(5, session.connectionPoolStats().max());
        }
    }
}
