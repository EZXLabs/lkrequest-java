package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.ffi.lk_chunk_view_t;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * Streaming HTTP response: headers are ready all at once, while the body is read incrementally and
 * blockingly via {@link #read()}.
 *
 * <p>Created by {@link Request#sendStreaming()}. The body is not fully buffered in memory, making it
 * suitable for large responses or process-as-you-receive scenarios. Only one read operation may be
 * in progress at a time (concurrent reads get a native busy error); it is recommended to loop until
 * {@code null} on a single thread (a virtual thread works). When done, you must {@link #close()}
 * (or use try-with-resources) to release the underlying connection.
 */
public final class StreamingResponse extends NativeHandle {

    StreamingResponse(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_streaming_response_free(handle));
    }

    /** HTTP status code (e.g. 200). */
    public int status() {
        return LkFfi.lk_streaming_response_status(handle()) & 0xFFFF;
    }

    /** Number of response headers (duplicate names are counted separately). */
    public int headerCount() {
        return (int) LkFfi.lk_streaming_response_header_count(handle());
    }

    /** Name of the response header at {@code index}. */
    public String headerName(int index) {
        Objects.checkIndex(index, headerCount());
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            int status = LkFfi.lk_streaming_response_header_name_at(handle(), index, outPtr, outLen);
            Ffi.checkNoErr(status, "lk_streaming_response_header_name_at");
            return Ffi.utf8String(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /** Raw byte value of the response header at {@code index}. */
    public byte[] headerValueBytes(int index) {
        Objects.checkIndex(index, headerCount());
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            int status = LkFfi.lk_streaming_response_header_value_at(handle(), index, outPtr, outLen);
            Ffi.checkNoErr(status, "lk_streaming_response_header_value_at");
            return Ffi.copyBytes(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /** Value of the response header at {@code index} (UTF-8 decoded). */
    public String headerValue(int index) {
        return new String(headerValueBytes(index), StandardCharsets.UTF_8);
    }

    /** All response headers; keys are case-insensitive, and duplicate names are aggregated into multiple values in order of appearance. */
    public Map<String, List<String>> headers() {
        int count = headerCount();
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < count; i++) {
            headers.computeIfAbsent(headerName(i), k -> new ArrayList<>()).add(headerValue(i));
        }
        return headers;
    }

    /** Returns the value of the first response header matching the given name (case-insensitive). */
    public Optional<String> firstHeader(String name) {
        Objects.requireNonNull(name, "name");
        int count = headerCount();
        for (int i = 0; i < count; i++) {
            if (headerName(i).equalsIgnoreCase(name)) {
                return Optional.of(headerValue(i));
            }
        }
        return Optional.empty();
    }

    /**
     * Blockingly reads the next body chunk; returns {@code null} at the end of the stream (EOF).
     *
     * <p>The returned bytes are an immediate copy of the native borrowed chunk and are safe to hold.
     * Calling again after EOF still returns {@code null} (idempotent).
     *
     * @return the next chunk of body bytes; {@code null} once the end of the stream is reached
     * @throws LkException if the read fails (connection dropped, decompression error, or the stream
     *                     is already closed / a concurrent read is in progress)
     */
    public byte[] read() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment chunk = lk_chunk_view_t.allocate(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_stream_read(handle(), chunk, outErr);
            Ffi.check(status, outErr);
            // Final-chunk convention: is_final=true carries no data; null represents EOF
            if (lk_chunk_view_t.is_final(chunk)) {
                return null;
            }
            return Ffi.copyBytes(lk_chunk_view_t.data(chunk), lk_chunk_view_t.len(chunk));
        }
    }

    /**
     * Asynchronously reads the next body chunk, returning a future immediately without blocking the
     * calling thread; at the end of the stream (EOF) the future completes with {@code null}.
     *
     * <p>Same semantics as {@link #read()} (chunk bytes are an immediate copy, EOF is represented by
     * {@code null}), but without blocking the current thread. Calling
     * {@link CompletableFuture#cancel(boolean) cancel} on the returned future propagates to native
     * and aborts this read. Only one read may be in progress at a time (concurrent reads get a busy
     * error).
     */
    public CompletableFuture<byte[]> readAsync() {
        Op op;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outOp = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_stream_read_async(handle(), outOp, outErr);
            Ffi.check(st, outErr);
            op = new Op(Ffi.readPtr(outOp));
        }
        return op.toFuture(StreamingResponse::takeChunk);
    }

    /** OK-branch result extraction: takes the chunk from the op (immediate copy); a final chunk returns {@code null} to signal EOF. */
    private static byte[] takeChunk(Op op) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment chunk = lk_chunk_view_t.allocate(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_op_take_chunk(op.ptr(), chunk, outErr);
            Ffi.check(st, outErr);
            if (lk_chunk_view_t.is_final(chunk)) {
                return null;
            }
            return Ffi.copyBytes(lk_chunk_view_t.data(chunk), lk_chunk_view_t.len(chunk));
        }
    }

    /**
     * Aborts this stream early: immediately releases the underlying connection and buffers and marks
     * the stream as closed (after which {@link #read()} / {@link #readAsync()} throw
     * {@link LkErrorCode#STREAM_CLOSED}, <b>note this differs from the EOF of a naturally completed
     * read</b>), but <b>does not release this handle</b>—the status code and header snapshot remain
     * readable. You still need to {@link #close()} to release the handle when done.
     */
    public void abort() {
        int st = LkFfi.lk_stream_close(handle());
        Ffi.checkNoErr(st, "lk_stream_close");
    }

    /** Phase timings and connection details of this request; every component is empty when native recorded nothing. */
    public RequestDiagnostics diagnostics() {
        return RequestDiagnostics.fromJson(diagnosticsJson());
    }

    /**
     * The attempt summary of this request; empty unless {@link Request#attemptSummary(boolean)} enabled it. It is
     * settled once the headers arrive: reading the body never sends the request again.
     */
    public Optional<AttemptSummary> attemptSummary() {
        return Optional.ofNullable(Ffi.copySnapshot(LkFfi::lk_streaming_response_copy_attempt_summary_json, handle()))
                .map(AttemptSummary::fromJson);
    }

    /** Reads the diagnostics JSON from native; {@code "{}"} when it provides none. */
    private String diagnosticsJson() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_streaming_response_get_diagnostics_json(handle(), outPtr);
            Ffi.checkNoErr(st, "lk_streaming_response_get_diagnostics_json");
            String json = Ffi.cStringOrNull(Ffi.readPtr(outPtr));
            return json == null ? "{}" : json;
        }
    }
}
