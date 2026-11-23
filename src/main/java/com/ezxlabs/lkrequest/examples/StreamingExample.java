package com.ezxlabs.lkrequest.examples;

import com.ezxlabs.lkrequest.Client;
import com.ezxlabs.lkrequest.Session;
import com.ezxlabs.lkrequest.StreamingResponse;

import java.util.concurrent.CompletableFuture;

/**
 * Streaming request example: demonstrates reading the response body incrementally with
 * {@link com.ezxlabs.lkrequest.Request#sendStreaming() sendStreaming} and
 * {@link com.ezxlabs.lkrequest.Request#sendStreamingAsync() sendStreamingAsync},
 * plus {@link StreamingResponse#abort() early abort}.
 *
 * <p><b>Difference from a plain {@code send()}</b>: {@code send()} buffers the whole body into memory at once;
 * streaming makes the response headers ready first, while the body is read block by block (blocking) via
 * {@link StreamingResponse#read() read()} ({@code null} is returned at EOF),
 * which suits large-file downloads or process-as-you-go, with memory usage independent of body size.
 *
 * <p>Note: only one read may be in progress on a given stream at any moment; loop reading until {@code null} on a single thread. See {@link RequestGetExample} for how to run.
 */
public final class StreamingExample {

    /** drip emits numbytes bytes in batches over duration seconds, making the incremental "receive-as-it-arrives" effect easy to observe. */
    private static final String DRIP_URL = "https://httpbin.org/drip?duration=1&numbytes=10&delay=0";
    /** stream-bytes returns N bytes of random data (chunked by chunk_size), used to demonstrate accumulating bytes and early abort. */
    private static final String BYTES_URL = "https://httpbin.org/stream-bytes/65536?chunk_size=8192";

    private StreamingExample() {
    }

    /** Program entry point: demonstrates synchronous streaming download, early abort, and asynchronous streaming download in turn. */
    public static void main(String[] args) {
        try (Client client = Client.create("chrome_149");
             Session session = client.newSession()) {
            syncStreamDownload(session);
            earlyAbort(session);
            asyncStreamDownload(session);
        }
    }

    /** Synchronous streaming download: loop {@code read()} until EOF, printing incremental progress per block and accumulating total bytes. */
    private static void syncStreamDownload(Session session) {
        System.out.println("== Synchronous streaming download (drip arrives in batches) ==");
        long start = System.nanoTime();
        try (StreamingResponse stream = session.get(DRIP_URL).sendStreaming()) {
            System.out.println("  headers ready status:" + stream.status()
                    + " content-type:" + stream.firstHeader("content-type").orElse("?"));
            long total = 0;
            int chunkNo = 0;
            byte[] chunk;
            while ((chunk = stream.read()) != null) { // read() returning null means EOF
                total += chunk.length;
                long ms = (System.nanoTime() - start) / 1_000_000;
                System.out.println("  block " + (++chunkNo) + ": " + chunk.length
                        + " bytes (total " + total + ", +" + ms + "ms)");
            }
            System.out.println("  download complete, " + total + " bytes / " + chunkNo + " blocks");
        }
    }

    /** Early abort: read only the first block then {@code abort()}, immediately releasing the underlying connection without reading the rest of the body. */
    private static void earlyAbort(Session session) {
        System.out.println("== Early abort ==");
        try (StreamingResponse stream = session.get(BYTES_URL).sendStreaming()) {
            byte[] first = stream.read();
            System.out.println("  read first block " + (first == null ? 0 : first.length) + " bytes, then abort");
            stream.abort(); // discard the remaining body and release the connection, no need to read the whole body
            // abort only releases the connection and buffers; the status-code / header snapshot is still readable
            System.out.println("  status still readable after abort: " + stream.status());
        }
    }

    /** Asynchronous streaming download: after {@code sendStreamingAsync} yields the stream, use {@code readAsync} to chain reads to EOF, never blocking the calling thread. */
    private static void asyncStreamDownload(Session session) {
        System.out.println("== Asynchronous streaming download ==");
        long total = session.get(BYTES_URL).sendStreamingAsync()
                .thenCompose(StreamingExample::drainAsync)
                .join();
        System.out.println("  async download complete, " + total + " bytes");
    }

    /** Drain the entire stream asynchronously: recursively readAsync to accumulate bytes, always closing the stream at the end whether it succeeds or fails. */
    private static CompletableFuture<Long> drainAsync(StreamingResponse stream) {
        return readLoop(stream, 0L)
                .whenComplete((bytes, ex) -> stream.close());
    }

    /** Recursively read the next block: if {@code null} (EOF) return the accumulated value, otherwise add it and keep reading. */
    private static CompletableFuture<Long> readLoop(StreamingResponse stream, long acc) {
        return stream.readAsync().thenCompose(chunk ->
                chunk == null
                        ? CompletableFuture.completedFuture(acc)
                        : readLoop(stream, acc + chunk.length));
    }
}
