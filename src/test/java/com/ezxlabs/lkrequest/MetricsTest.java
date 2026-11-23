package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Global metrics snapshot test.
 *
 * <p>Note: metrics are only accumulated when the native library is built with the
 * {@code telemetry} feature; otherwise every field stays 0. This test therefore only
 * verifies that the snapshot is readable and its fields are non-negative, without
 * asserting any specific counter growth.
 */
class MetricsTest {

    /** The snapshot is readable and every field is non-negative. */
    @Test
    void snapshotReturnsNonNegativeFields() {
        NativeSupport.assumeNativeLoaded();
        LkMetrics.Snapshot s = LkMetrics.snapshot();
        assertNotNull(s);
        assertTrue(s.bytesIn() >= 0);
        assertTrue(s.bytesOut() >= 0);
        assertTrue(s.requestsTotal() >= 0);
        assertTrue(s.requestsFailed() >= 0);
        assertTrue(s.activeConnections() >= 0);
        assertTrue(s.totalConnections() >= 0);
    }
}
