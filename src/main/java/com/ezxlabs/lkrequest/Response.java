package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

/**
 * HTTP response. Carries the status code, response headers, and response body; readable across threads (read-only).
 *
 * <p>The body / header data is owned by the native side; each accessor in this class copies it into Java objects
 * on demand while the handle is alive, so reads must complete before {@link #close()}.
 */
public final class Response extends NativeHandle {

    Response(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_response_free(handle));
    }

    /** HTTP status code (e.g. 200, 404). */
    public int status() {
        return LkFfi.lk_response_status(handle()) & 0xFFFF;
    }

    /** Raw bytes of the response body. */
    public byte[] body() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            int status = LkFfi.lk_response_body(handle(), outPtr, outLen);
            Ffi.checkNoErr(status, "lk_response_body");
            return Ffi.copyBytes(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /** Response body decoded as text using the response charset. */
    public String text() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_response_text(handle(), outPtr, outLen, outErr);
            Ffi.check(status, outErr);
            return Ffi.utf8String(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /** {@code Content-Length}; -1 when unknown (e.g. chunked transfer). */
    public long contentLength() {
        return LkFfi.lk_response_content_length(handle());
    }

    /** Final response URL (after redirects). */
    public String url() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            int status = LkFfi.lk_response_url(handle(), outPtr, outLen);
            Ffi.checkNoErr(status, "lk_response_url");
            return Ffi.utf8String(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /** HTTP version the request declared. */
    public HttpVersion version() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outVersion = Ffi.intSlot(arena);
            int status = LkFfi.lk_response_version(handle(), outVersion);
            Ffi.checkNoErr(status, "lk_response_version");
            return HttpVersion.fromCode(Ffi.readInt(outVersion));
        }
    }

    /** HTTP version actually negotiated. */
    public HttpVersion negotiatedVersion() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outVersion = Ffi.intSlot(arena);
            int status = LkFfi.lk_response_negotiated_version(handle(), outVersion);
            Ffi.checkNoErr(status, "lk_response_negotiated_version");
            return HttpVersion.fromCode(Ffi.readInt(outVersion));
        }
    }

    /** Number of response headers (headers with the same name are counted separately). */
    public int headerCount() {
        return (int) LkFfi.lk_response_header_count(handle());
    }

    /** Name of the {@code index}-th response header. */
    public String headerName(int index) {
        Objects.checkIndex(index, headerCount());
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            int status = LkFfi.lk_response_header_name_at(handle(), index, outPtr, outLen);
            Ffi.checkNoErr(status, "lk_response_header_name_at");
            return Ffi.utf8String(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /** Raw byte value of the {@code index}-th response header. */
    public byte[] headerValueBytes(int index) {
        Objects.checkIndex(index, headerCount());
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            int status = LkFfi.lk_response_header_value_at(handle(), index, outPtr, outLen);
            Ffi.checkNoErr(status, "lk_response_header_value_at");
            return Ffi.copyBytes(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /** Value of the {@code index}-th response header (UTF-8 decoded). */
    public String headerValue(int index) {
        return new String(headerValueBytes(index), StandardCharsets.UTF_8);
    }

    /** All response headers, keyed case-insensitively; headers with the same name are aggregated into multiple values in order of appearance. */
    public Map<String, List<String>> headers() {
        int count = headerCount();
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (int i = 0; i < count; i++) {
            headers.computeIfAbsent(headerName(i), k -> new ArrayList<>()).add(headerValue(i));
        }
        return headers;
    }

    /** Returns the first matching header value by name (case-insensitive). */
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
     * Throws {@link LkException} if the status code is 4xx/5xx, otherwise returns itself for chaining.
     */
    public Response errorForStatus() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_response_error_for_status(handle(), outErr);
            Ffi.check(status, outErr);
            return this;
        }
    }

    /** A single response cookie (from {@code Set-Cookie}). */
    public record Cookie(String name, String value) {
    }

    /** Number of {@code Set-Cookie} entries in the response. */
    public long cookieCount() {
        return LkFfi.lk_response_cookie_count(handle());
    }

    /** Name and value of the {@code index}-th response cookie. */
    public Cookie cookieAt(long index) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outNamePtr = Ffi.ptrSlot(arena);
            MemorySegment outNameLen = Ffi.lenSlot(arena);
            MemorySegment outValuePtr = Ffi.ptrSlot(arena);
            MemorySegment outValueLen = Ffi.lenSlot(arena);
            int status = LkFfi.lk_response_cookie_at(
                    handle(), index, outNamePtr, outNameLen, outValuePtr, outValueLen);
            Ffi.checkNoErr(status, "lk_response_cookie_at");
            String name = Ffi.utf8String(Ffi.readPtr(outNamePtr), Ffi.readLen(outNameLen));
            String value = Ffi.utf8String(Ffi.readPtr(outValuePtr), Ffi.readLen(outValueLen));
            return new Cookie(name, value);
        }
    }

    /** All response cookies, in order of appearance. */
    public List<Cookie> cookies() {
        long count = cookieCount();
        List<Cookie> cookies = new ArrayList<>((int) count);
        for (long i = 0; i < count; i++) {
            cookies.add(cookieAt(i));
        }
        return cookies;
    }

    // ---------------- Redirect chain ----------------

    /** A single hop in the redirect chain: the redirect URL and that hop's response status code. */
    public record Redirect(String url, int status) {
    }

    /** Whether any redirect occurred. */
    public boolean wasRedirected() {
        return LkFfi.lk_response_was_redirected(handle());
    }

    /** Number of redirect hops. */
    public long redirectCount() {
        return LkFfi.lk_response_redirect_count(handle());
    }

    /** The URL and status code of the {@code index}-th redirect hop. */
    public Redirect redirectAt(long index) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outUrlPtr = Ffi.ptrSlot(arena);
            MemorySegment outUrlLen = Ffi.lenSlot(arena);
            MemorySegment outStatus = arena.allocate(ValueLayout.JAVA_SHORT);
            int st = LkFfi.lk_response_redirect_at(handle(), index, outUrlPtr, outUrlLen, outStatus);
            Ffi.checkNoErr(st, "lk_response_redirect_at");
            String url = Ffi.utf8String(Ffi.readPtr(outUrlPtr), Ffi.readLen(outUrlLen));
            int status = outStatus.get(ValueLayout.JAVA_SHORT, 0) & 0xFFFF;
            return new Redirect(url, status);
        }
    }

    /** The full redirect chain, in order of occurrence. */
    public List<Redirect> redirects() {
        long count = redirectCount();
        List<Redirect> list = new ArrayList<>((int) count);
        for (long i = 0; i < count; i++) {
            list.add(redirectAt(i));
        }
        return list;
    }

    /** Phase timings and connection details of this request; every component is empty when native recorded nothing. */
    public RequestDiagnostics diagnostics() {
        return RequestDiagnostics.fromJson(diagnosticsJson());
    }

    /** The attempt summary of this request; empty unless {@link Request#attemptSummary(boolean)} enabled it. */
    public Optional<AttemptSummary> attemptSummary() {
        return Optional.ofNullable(Ffi.copySnapshot(LkFfi::lk_response_copy_attempt_summary_json, handle()))
                .map(AttemptSummary::fromJson);
    }

    /** Reads the diagnostics JSON from native; {@code "{}"} when it provides none. */
    private String diagnosticsJson() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_response_get_diagnostics_json(handle(), outPtr);
            Ffi.checkNoErr(st, "lk_response_get_diagnostics_json");
            String json = Ffi.cStringOrNull(Ffi.readPtr(outPtr));
            return json == null ? "{}" : json;
        }
    }
}
