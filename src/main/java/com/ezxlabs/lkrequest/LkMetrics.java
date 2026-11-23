package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.ffi.lk_metrics_snapshot_t;
import com.ezxlabs.lkrequest.internal.Ffi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/**
 * Global runtime metrics: reads a read-only snapshot of process-level cumulative counters.
 *
 * <p><b>Note</b>: counters are only actually accumulated when the native library is built with the
 * {@code telemetry} feature; otherwise every field stays 0.
 */
public final class LkMetrics {

    /** Metrics snapshot: cumulative bytes in/out, total/failed request counts, and active/total connection counts. */
    public record Snapshot(long bytesIn, long bytesOut, long requestsTotal, long requestsFailed,
                           long activeConnections, long totalConnections) {
    }

    private LkMetrics() {
    }

    /** Reads the current global metrics snapshot. */
    public static Snapshot snapshot() {
        LkRequest.init();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment out = lk_metrics_snapshot_t.allocate(arena);
            int st = LkFfi.lk_metrics_snapshot(out);
            Ffi.checkNoErr(st, "lk_metrics_snapshot");
            return new Snapshot(
                    lk_metrics_snapshot_t.bytes_in(out),
                    lk_metrics_snapshot_t.bytes_out(out),
                    lk_metrics_snapshot_t.requests_total(out),
                    lk_metrics_snapshot_t.requests_failed(out),
                    lk_metrics_snapshot_t.active_connections(out),
                    lk_metrics_snapshot_t.total_connections(out));
        }
    }
}
