package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.ffi.lk_form_pair_t;
import com.ezxlabs.lkrequest.ffi.lk_string_view_t;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Single-use request builder. Configure fluently, then call {@link #send()} to execute synchronously.
 *
 * <p><b>Single use</b>: a {@code Request} can only be {@code send()} once; once sent, its configuration
 * is taken over by the native side and the handle is automatically freed immediately after. If you build
 * a request but do not send it, release it with try-with-resources or {@link #close()}.
 *
 * <p>Not thread-safe: do not configure the same request concurrently from multiple threads.
 */
public final class Request extends NativeHandle {

    private boolean sent = false;

    private Request(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_request_free(handle));
    }

    static Request create(Session session, String method, String url) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(url, "url");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment methodSeg = Ffi.utf8(arena, method);
            MemorySegment urlSeg = Ffi.utf8(arena, url);
            MemorySegment outRequest = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_request_new(
                    session.ptr(),
                    methodSeg, methodSeg.byteSize(),
                    urlSeg, urlSeg.byteSize(),
                    outRequest, outErr);
            Ffi.check(status, outErr);
            return new Request(Ffi.readPtr(outRequest));
        }
    }

    /** Package-private factory: wraps a raw request handle created by a session-pool guard as a Request (its lifecycle is independent of the guard). */
    static Request fromHandle(MemorySegment handle) {
        return new Request(handle);
    }

    /** Appends a request header. */
    public Request header(String name, String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = Ffi.utf8(arena, name);
            MemorySegment valueSeg = Ffi.utf8(arena, value);
            int status = LkFfi.lk_request_add_header(
                    handle(), nameSeg, nameSeg.byteSize(), valueSeg, valueSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_add_header");
        }
        return this;
    }

    /** Sets a cookie for this request (appended to the Cookie header). */
    public Request cookie(String name, String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = Ffi.utf8(arena, name);
            MemorySegment valueSeg = Ffi.utf8(arena, value);
            int status = LkFfi.lk_request_set_cookie(
                    handle(), nameSeg, nameSeg.byteSize(), valueSeg, valueSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_set_cookie");
        }
        return this;
    }

    /** Sets a cookie for this request, overriding any existing value with the same name (including one from the session cookie store). */
    public Request cookieOverride(String name, String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = Ffi.utf8(arena, name);
            MemorySegment valueSeg = Ffi.utf8(arena, value);
            int status = LkFfi.lk_request_set_cookie_override(
                    handle(), nameSeg, nameSeg.byteSize(), valueSeg, valueSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_set_cookie_override");
        }
        return this;
    }

    /** Specifies the relative position of a header within the request header order (fingerprint control). */
    public Request headerOrder(String name) {
        Objects.requireNonNull(name, "name");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = Ffi.utf8(arena, name);
            int status = LkFfi.lk_request_add_header_order(handle(), nameSeg, nameSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_add_header_order");
        }
        return this;
    }

    /** Specifies the relative position of a cookie within the Cookie header (fingerprint control). */
    public Request cookieOrder(String name) {
        Objects.requireNonNull(name, "name");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = Ffi.utf8(arena, name);
            int status = LkFfi.lk_request_add_cookie_order(handle(), nameSeg, nameSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_add_cookie_order");
        }
        return this;
    }

    /** Specifies the relative position of a header within the HTTP/3 request header order (fingerprint control). */
    public Request h3HeaderOrder(String name) {
        Objects.requireNonNull(name, "name");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = Ffi.utf8(arena, name);
            int status = LkFfi.lk_request_add_h3_header_order(handle(), nameSeg, nameSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_add_h3_header_order");
        }
        return this;
    }

    /**
     * Overrides the weight in this request's legacy HTTP/2 HEADERS priority (fingerprint control), independently of
     * the HTTP {@code priority} header, the stream dependency and the exclusive flag.
     *
     * <p>{@code weight} is the byte sent on the wire, 0 to 255 (RFC 7540 adds one to get the 1 to 256 weight). It only
     * replaces a priority the fingerprint profile already sends: profiles without legacy HEADERS priority are left
     * unchanged, and HTTP/1.1 and HTTP/3 ignore it.
     *
     * @throws IllegalArgumentException if {@code weight} is outside 0 to 255
     */
    public Request h2PriorityWeight(int weight) {
        if (weight < 0 || weight > 0xFF) {
            throw new IllegalArgumentException("weight out of range 0-255: " + weight);
        }
        ensureNotSent();
        int status = LkFfi.lk_request_set_h2_priority_weight(handle(), weight);
        Ffi.checkNoErr(status, "lk_request_set_h2_priority_weight");
        return this;
    }

    /** Appends a URL query parameter. */
    public Request query(String key, String value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment keySeg = Ffi.utf8(arena, key);
            MemorySegment valueSeg = Ffi.utf8(arena, value);
            int status = LkFfi.lk_request_add_query(
                    handle(), keySeg, keySeg.byteSize(), valueSeg, valueSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_add_query");
        }
        return this;
    }

    /** Sets the raw byte request body. */
    public Request body(byte[] data) {
        Objects.requireNonNull(data, "data");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment dataSeg = Ffi.bytes(arena, data);
            int status = LkFfi.lk_request_set_body_bytes(handle(), dataSeg, dataSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_set_body_bytes");
        }
        return this;
    }

    /** Sets the text request body (UTF-8). */
    public Request text(String text) {
        Objects.requireNonNull(text, "text");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment textSeg = Ffi.utf8(arena, text);
            int status = LkFfi.lk_request_set_text_body(handle(), textSeg, textSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_set_text_body");
        }
        return this;
    }

    /** Sets the JSON request body (automatically adds {@code content-type: application/json}). */
    public Request json(String json) {
        Objects.requireNonNull(json, "json");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment jsonSeg = Ffi.utf8(arena, json);
            int status = LkFfi.lk_request_set_json_text(handle(), jsonSeg, jsonSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_set_json_text");
        }
        return this;
    }

    /**
     * Sets an {@code application/x-www-form-urlencoded} form body.
     *
     * <p>Encoded in the iteration order of {@code fields}; a {@link Map} cannot hold duplicate field
     * names, so if you need repeated keys, assemble the form string yourself and send it via
     * {@link #text(String)}.
     */
    public Request form(Map<String, String> fields) {
        Objects.requireNonNull(fields, "fields");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            int count = fields.size();
            MemorySegment pairs = lk_form_pair_t.allocateArray(count, arena);
            int i = 0;
            for (Map.Entry<String, String> entry : fields.entrySet()) {
                MemorySegment nameSeg = Ffi.utf8(arena, Objects.requireNonNull(entry.getKey(), "field name"));
                MemorySegment valueSeg = Ffi.utf8(arena, Objects.requireNonNull(entry.getValue(), "field value"));
                MemorySegment pair = lk_form_pair_t.asSlice(pairs, i);
                MemorySegment nameView = lk_form_pair_t.name(pair);
                lk_string_view_t.ptr(nameView, nameSeg);
                lk_string_view_t.len(nameView, nameSeg.byteSize());
                MemorySegment valueView = lk_form_pair_t.value(pair);
                lk_string_view_t.ptr(valueView, valueSeg);
                lk_string_view_t.len(valueView, valueSeg.byteSize());
                i++;
            }
            int status = LkFfi.lk_request_set_form(handle(), pairs, count);
            Ffi.checkNoErr(status, "lk_request_set_form");
        }
        return this;
    }

    /**
     * Sets the {@code multipart/form-data} request body.
     *
     * <p>The native multipart handle lives only within this method: on success its ownership transfers
     * to the native side (it must not, and need not, be freed again); if any step fails it is freed
     * within this method, so nothing leaks.
     */
    public Request multipart(MultipartBody body) {
        Objects.requireNonNull(body, "body");
        ensureNotSent();
        MemorySegment multipart = LkFfi.lk_multipart_new();
        if (multipart == null || multipart.address() == 0) {
            throw new LkException("lk_multipart_new returned a null pointer",
                    LkErrorCode.UNKNOWN.code(), LkPhase.NONE.code(), false, -1, null);
        }
        boolean consumed = false;
        try (Arena arena = Arena.ofConfined()) {
            for (MultipartBody.Part part : body.parts()) {
                switch (part) {
                    case MultipartBody.TextPart text -> {
                        MemorySegment nameSeg = Ffi.utf8(arena, text.name());
                        MemorySegment valueSeg = Ffi.utf8(arena, text.value());
                        int st = LkFfi.lk_multipart_add_text(multipart,
                                nameSeg, nameSeg.byteSize(), valueSeg, valueSeg.byteSize());
                        Ffi.checkNoErr(st, "lk_multipart_add_text");
                    }
                    case MultipartBody.FilePart file -> {
                        MemorySegment nameSeg = Ffi.utf8(arena, file.name());
                        MemorySegment filenameSeg = Ffi.utf8(arena, file.filename());
                        MemorySegment contentTypeSeg = Ffi.utf8(arena, file.contentType());
                        MemorySegment dataSeg = Ffi.bytes(arena, file.data());
                        int st = LkFfi.lk_multipart_add_file(multipart,
                                nameSeg, nameSeg.byteSize(),
                                filenameSeg, filenameSeg.byteSize(),
                                contentTypeSeg, contentTypeSeg.byteSize(),
                                dataSeg, dataSeg.byteSize());
                        Ffi.checkNoErr(st, "lk_multipart_add_file");
                    }
                }
            }
            int status = LkFfi.lk_request_set_multipart(handle(), multipart);
            Ffi.checkNoErr(status, "lk_request_set_multipart");
            consumed = true;
        } finally {
            // On success the native side has taken over and freed the multipart; on failure/exception ownership is still ours, so we must free it
            if (!consumed) {
                LkFfi.lk_multipart_free(multipart);
            }
        }
        return this;
    }

    /**
     * Overrides the client's total timeout for this request ({@link ClientBuilder#timeoutTotal}); the phase timeouts
     * still apply.
     */
    public Request timeout(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        ensureNotSent();
        int status = LkFfi.lk_request_set_timeout(handle(), timeout.toMillis());
        Ffi.checkNoErr(status, "lk_request_set_timeout");
        return this;
    }

    /**
     * Caps how many times this request may be sent again while it recovers from a failure; see
     * {@link ClientBuilder#extraHttpAttemptLimit(long)}. It may tighten the limit inherited from the session or client
     * but not relax it.
     *
     * @throws LkException              with {@link LkErrorCode#INVALID_CONFIG} if {@code limit} exceeds the inherited
     *                                  limit; the previous setting is kept
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    public Request extraHttpAttemptLimit(long limit) {
        ensureNotSent();
        AttemptLimit.set(LkFfi::lk_request_set_extra_http_attempt_limit, handle(), limit);
        return this;
    }

    /** Removes the limit set by {@link #extraHttpAttemptLimit(long)}, so this request inherits the session's again. */
    public Request clearExtraHttpAttemptLimit() {
        ensureNotSent();
        AttemptLimit.clear(LkFfi::lk_request_clear_extra_http_attempt_limit, handle());
        return this;
    }

    /** The extra HTTP attempt limit as set on this request and as in force for it, inheritance included. */
    public AttemptLimit extraHttpAttemptLimit() {
        ensureNotSent();
        return AttemptLimit.read(LkFfi::lk_request_get_extra_http_attempt_limit, handle());
    }

    /**
     * Caps how many TCP and QUIC connections this request may start; see
     * {@link ClientBuilder#connectAttemptLimit(long)}. It may tighten the limit inherited from the session or client
     * but not relax it.
     *
     * @throws LkException              with {@link LkErrorCode#INVALID_CONFIG} if {@code limit} exceeds the inherited
     *                                  limit; the previous setting is kept
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    public Request connectAttemptLimit(long limit) {
        ensureNotSent();
        AttemptLimit.set(LkFfi::lk_request_set_connect_attempt_limit, handle(), limit);
        return this;
    }

    /** Removes the limit set by {@link #connectAttemptLimit(long)}, so this request inherits the session's again. */
    public Request clearConnectAttemptLimit() {
        ensureNotSent();
        AttemptLimit.clear(LkFfi::lk_request_clear_connect_attempt_limit, handle());
        return this;
    }

    /** The connect attempt limit as set on this request and as in force for it, inheritance included. */
    public AttemptLimit connectAttemptLimit() {
        ensureNotSent();
        return AttemptLimit.read(LkFfi::lk_request_get_connect_attempt_limit, handle());
    }

    /**
     * Whether to record an {@link AttemptSummary} of this request, read afterwards from
     * {@link Response#attemptSummary()}, {@link StreamingResponse#attemptSummary()} or
     * {@link LkException#attemptSummary()} (disabled by default). It changes neither the diagnostics nor any retry.
     */
    public Request attemptSummary(boolean enabled) {
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outErr = Ffi.ptrSlot(arena);
            Ffi.check(LkFfi.lk_request_enable_attempt_summary(handle(), enabled, outErr), outErr);
        }
        return this;
    }

    /** Specifies a proxy URL for this request alone (overrides the session proxy). */
    public Request proxy(String url) {
        Objects.requireNonNull(url, "url");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            int status = LkFfi.lk_request_set_proxy(handle(), u, u.byteSize());
            Ffi.checkNoErr(status, "lk_request_set_proxy");
        }
        return this;
    }

    /** Sets {@code Accept-Encoding} for this request: pass the compression algorithms to enable. */
    public Request acceptEncoding(AcceptEncoding... encodings) {
        Objects.requireNonNull(encodings, "encodings");
        ensureNotSent();
        int status = LkFfi.lk_request_set_accept_encoding(handle(), AcceptEncoding.bits(encodings));
        Ffi.checkNoErr(status, "lk_request_set_accept_encoding");
        return this;
    }

    /** Whether to automatically decompress the response body (enabled by default). */
    public Request autoDecompress(boolean enabled) {
        ensureNotSent();
        int status = LkFfi.lk_request_set_auto_decompress(handle(), enabled);
        Ffi.checkNoErr(status, "lk_request_set_auto_decompress");
        return this;
    }

    /** Specifies the HTTP version declared for this request. */
    public Request version(HttpVersion version) {
        Objects.requireNonNull(version, "version");
        ensureNotSent();
        int status = LkFfi.lk_request_set_version(handle(), version.code());
        Ffi.checkNoErr(status, "lk_request_set_version");
        return this;
    }

    /** Specifies the preferred HTTP negotiation strategy for this request (e.g. a specific version only, or H3 fallback). */
    public Request preferredHttpVersion(PreferredHttpVersion version) {
        Objects.requireNonNull(version, "version");
        ensureNotSent();
        int status = LkFfi.lk_request_set_preferred_http_version(handle(), version.code());
        Ffi.checkNoErr(status, "lk_request_set_preferred_http_version");
        return this;
    }

    /** Sets HTTP Basic authentication. */
    public Request basicAuth(String username, String password) {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(password, "password");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment userSeg = Ffi.utf8(arena, username);
            MemorySegment passSeg = Ffi.utf8(arena, password);
            int status = LkFfi.lk_request_set_basic_auth(
                    handle(), userSeg, userSeg.byteSize(), passSeg, passSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_set_basic_auth");
        }
        return this;
    }

    /** Sets Bearer Token authentication. */
    public Request bearerAuth(String token) {
        Objects.requireNonNull(token, "token");
        ensureNotSent();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment tokenSeg = Ffi.utf8(arena, token);
            int status = LkFfi.lk_request_set_bearer_auth(handle(), tokenSeg, tokenSeg.byteSize());
            Ffi.checkNoErr(status, "lk_request_set_bearer_auth");
        }
        return this;
    }

    /**
     * Sends the request synchronously and returns the response.
     *
     * <p>Once called, the request is consumed and the handle is automatically freed (regardless of
     * success or failure); it cannot be sent again.
     *
     * @throws LkException if sending or establishing the connection fails
     */
    public Response send() {
        ensureNotSent();
        sent = true;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outResponse = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_request_send(handle(), outResponse, outErr);
            Ffi.check(status, outErr);
            return new Response(Ffi.readPtr(outResponse));
        } finally {
            close();
        }
    }

    /**
     * Sends a streaming request synchronously: blocks until the response headers are ready, then returns
     * a {@link StreamingResponse} for reading the response body incrementally.
     *
     * <p>Once called, the request is consumed and the Request handle is freed; it cannot be sent again
     * (same as {@link #send()}). The returned stream must be {@link StreamingResponse#close() close}d
     * when done (or use try-with-resources).
     *
     * @throws LkException if sending or establishing the connection fails
     */
    public StreamingResponse sendStreaming() {
        ensureNotSent();
        sent = true;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outStream = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_request_send_streaming(handle(), outStream, outErr);
            Ffi.check(status, outErr);
            return new StreamingResponse(Ffi.readPtr(outStream));
        } finally {
            close();
        }
    }

    /**
     * Sends the request asynchronously, returning a {@link CompletableFuture} immediately without
     * blocking the calling thread.
     *
     * <p>Once the request is submitted to the internal tokio runtime it is consumed and the Request
     * handle is freed; it cannot be sent again (same as {@link #send()}). Internally a virtual thread
     * blocks on {@code lk_op_wait} awaiting completion, then completes the future with the result.
     *
     * <p>Calling {@link CompletableFuture#cancel(boolean) cancel} on the returned future propagates to
     * the native side and actually aborts the in-progress underlying request.
     *
     * <p>Note: the waiting virtual thread pins its carrier thread because it blocks in a native call, so
     * in highly concurrent async scenarios the degree of parallelism is limited by the number of carrier
     * threads (this may be switched to a platform thread pool in a future milestone).
     *
     * @throws LkException if submission fails (e.g. the maximum number of in-flight operations is reached)
     */
    public CompletableFuture<Response> sendAsync() {
        ensureNotSent();
        sent = true;
        Op op;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outOp = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_request_send_async(handle(), outOp, outErr);
            Ffi.check(status, outErr);
            op = new Op(Ffi.readPtr(outOp));
        } finally {
            close();
        }
        return op.toFuture(Request::takeResponse);
    }

    /**
     * Sends a streaming request asynchronously, returning a {@link CompletableFuture} immediately without
     * blocking the calling thread.
     *
     * <p>Same semantics as {@link #sendAsync()}, except the future completes with a
     * {@link StreamingResponse} for reading a large response body incrementally. Once the request is
     * submitted to the internal tokio runtime it is consumed and the Request handle is freed; it cannot
     * be sent again.
     *
     * <p>Calling {@link CompletableFuture#cancel(boolean) cancel} on the returned future propagates to
     * the native side to abort the request; if the future has already completed normally, the returned
     * stream must be {@link StreamingResponse#close() close}d yourself (or use try-with-resources).
     *
     * @throws LkException if submission fails (e.g. the maximum number of in-flight operations is reached)
     */
    public CompletableFuture<StreamingResponse> sendStreamingAsync() {
        ensureNotSent();
        sent = true;
        Op op;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outOp = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_request_send_streaming_async(handle(), outOp, outErr);
            Ffi.check(status, outErr);
            op = new Op(Ffi.readPtr(outOp));
        } finally {
            close();
        }
        return op.toFuture(Request::takeStreamingResponse);
    }

    /** OK-branch result retrieval: takes the plain response and wraps it as a {@link Response}. */
    private static Response takeResponse(Op op) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outResp = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_op_take_response(op.ptr(), outResp, outErr);
            Ffi.check(st, outErr);
            return new Response(Ffi.readPtr(outResp));
        }
    }

    /** OK-branch result retrieval: takes the streaming response and wraps it as a {@link StreamingResponse}. */
    private static StreamingResponse takeStreamingResponse(Op op) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outStream = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_op_take_streaming_response(op.ptr(), outStream, outErr);
            Ffi.check(st, outErr);
            return new StreamingResponse(Ffi.readPtr(outStream));
        }
    }

    private void ensureNotSent() {
        if (sent) {
            throw new IllegalStateException("Request already sent; a Request cannot be reused");
        }
    }
}
