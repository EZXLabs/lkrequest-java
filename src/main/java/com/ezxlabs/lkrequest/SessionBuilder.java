package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.time.Duration;
import java.util.Objects;

/**
 * {@link Session} builder: chained configuration of redirects, proxy, retries, timeouts, compression,
 * header/cookie ordering, etc., finalized with {@link #build()}.
 *
 * <p>A successful {@code build()} also frees this builder (native does not take ownership of the builder),
 * so this object must not be reused after build.
 */
public final class SessionBuilder extends NativeHandle {

    /** Creates a session builder from the given client; the session shares that client's fingerprint and configuration. */
    public SessionBuilder(Client client) {
        this(LkFfi.lk_session_builder_new(Objects.requireNonNull(client, "client").ptr()));
    }

    private SessionBuilder(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_session_builder_free(handle));
    }

    /** Disables following redirects. */
    public SessionBuilder disableRedirects() {
        Ffi.checkNoErr(LkFfi.lk_session_builder_disable_redirects(handle()),
                "lk_session_builder_disable_redirects");
        return this;
    }

    /** Maximum number of redirect hops. */
    public SessionBuilder maxRedirects(int max) {
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_max_redirects(handle(), max),
                "lk_session_builder_set_max_redirects");
        return this;
    }

    /** Sets the session proxy URL. */
    public SessionBuilder proxy(String url) {
        Objects.requireNonNull(url, "url");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            Ffi.checkNoErr(LkFfi.lk_session_builder_set_proxy(handle(), u, u.byteSize()),
                    "lk_session_builder_set_proxy");
        }
        return this;
    }

    /** Sets the session proxy from a {@link ProxyConfig}, for credentials a URL cannot express; the config is copied. */
    public SessionBuilder proxy(ProxyConfig config) {
        Objects.requireNonNull(config, "config");
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_proxy_config(handle(), config.ptr()),
                "lk_session_builder_set_proxy_config");
        return this;
    }

    /** Idle connection reclamation timeout. */
    public SessionBuilder idleTimeout(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_idle_timeout(handle(), timeout.toMillis()),
                "lk_session_builder_set_idle_timeout");
        return this;
    }

    /** Maximum number of connections for the session. */
    public SessionBuilder maxConnections(long max) {
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_max_connections(handle(), max),
                "lk_session_builder_set_max_connections");
        return this;
    }

    /** Uses HTTP/1 only. */
    public SessionBuilder http1Only() {
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_http1_only(handle()),
                "lk_session_builder_set_http1_only");
        return this;
    }

    /** Uses HTTP/2 only. */
    public SessionBuilder http2Only() {
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_http2_only(handle()),
                "lk_session_builder_set_http2_only");
        return this;
    }

    /** Uses HTTP/3 only. */
    public SessionBuilder http3Only() {
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_http3_only(handle()),
                "lk_session_builder_set_http3_only");
        return this;
    }

    /** Prefers HTTP/3, falling back to HTTP/2 or HTTP/1 on failure. */
    public SessionBuilder http3WithFallback() {
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_http3_with_fallback(handle()),
                "lk_session_builder_set_http3_with_fallback");
        return this;
    }

    /** Fixed-interval retry strategy. */
    public SessionBuilder retryFixed(int maxRetries, Duration interval) {
        Objects.requireNonNull(interval, "interval");
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_retry_fixed(handle(), maxRetries, interval.toMillis()),
                "lk_session_builder_set_retry_fixed");
        return this;
    }

    /** Exponential-backoff retry strategy (optional jitter). */
    public SessionBuilder retryExponential(int maxRetries, Duration baseDelay, Duration maxDelay,
                                           boolean jitter) {
        Objects.requireNonNull(baseDelay, "baseDelay");
        Objects.requireNonNull(maxDelay, "maxDelay");
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_retry_exponential(
                        handle(), maxRetries, baseDelay.toMillis(), maxDelay.toMillis(), jitter),
                "lk_session_builder_set_retry_exponential");
        return this;
    }

    /** Default {@code Accept-Encoding}: pass the compression algorithms to enable (pass none to clear). */
    public SessionBuilder defaultAcceptEncoding(AcceptEncoding... encodings) {
        Objects.requireNonNull(encodings, "encodings");
        Ffi.checkNoErr(LkFfi.lk_session_builder_set_default_accept_encoding(
                handle(), AcceptEncoding.bits(encodings)), "lk_session_builder_set_default_accept_encoding");
        return this;
    }

    /** Specifies the relative position of a header within the request header order (fingerprint control). */
    public SessionBuilder addHeaderOrder(String name) {
        Objects.requireNonNull(name, "name");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.utf8(arena, name);
            Ffi.checkNoErr(LkFfi.lk_session_builder_add_header_order(handle(), n, n.byteSize()),
                    "lk_session_builder_add_header_order");
        }
        return this;
    }

    /** Specifies the relative position of a header within the HTTP/3 request header order (fingerprint control). */
    public SessionBuilder h3HeaderOrder(String name) {
        Objects.requireNonNull(name, "name");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.utf8(arena, name);
            Ffi.checkNoErr(LkFfi.lk_session_builder_add_h3_header_order(handle(), n, n.byteSize()),
                    "lk_session_builder_add_h3_header_order");
        }
        return this;
    }

    /** Specifies the relative position of a cookie within the Cookie header (fingerprint control). */
    public SessionBuilder addCookieOrder(String name) {
        Objects.requireNonNull(name, "name");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.utf8(arena, name);
            Ffi.checkNoErr(LkFfi.lk_session_builder_add_cookie_order(handle(), n, n.byteSize()),
                    "lk_session_builder_add_cookie_order");
        }
        return this;
    }

    /** ECH (Encrypted Client Hello) configuration. */
    public SessionBuilder echConfig(byte[] data) {
        Objects.requireNonNull(data, "data");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment d = Ffi.bytes(arena, data);
            Ffi.checkNoErr(LkFfi.lk_session_builder_set_ech_config(handle(), d, d.byteSize()),
                    "lk_session_builder_set_ech_config");
        }
        return this;
    }

    /**
     * Caps how many times each request of this session may be sent again while it recovers from a failure; see
     * {@link ClientBuilder#extraHttpAttemptLimit(long)}. It may tighten the client's limit but not relax it.
     *
     * @throws LkException              with {@link LkErrorCode#INVALID_CONFIG} if {@code limit} exceeds the client's
     *                                  limit; the previous setting is kept
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    public SessionBuilder extraHttpAttemptLimit(long limit) {
        AttemptLimit.set(LkFfi::lk_session_builder_set_extra_http_attempt_limit, handle(), limit);
        return this;
    }

    /** Removes the limit set by {@link #extraHttpAttemptLimit(long)}, so the session inherits the client's again. */
    public SessionBuilder clearExtraHttpAttemptLimit() {
        AttemptLimit.clear(LkFfi::lk_session_builder_clear_extra_http_attempt_limit, handle());
        return this;
    }

    /** The extra HTTP attempt limit as set on this builder and as in force for the session it builds. */
    public AttemptLimit extraHttpAttemptLimit() {
        return AttemptLimit.read(LkFfi::lk_session_builder_get_extra_http_attempt_limit, handle());
    }

    /**
     * Caps how many TCP and QUIC connections each request of this session may start; see
     * {@link ClientBuilder#connectAttemptLimit(long)}. It may tighten the client's limit but not relax it.
     *
     * @throws LkException              with {@link LkErrorCode#INVALID_CONFIG} if {@code limit} exceeds the client's
     *                                  limit; the previous setting is kept
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    public SessionBuilder connectAttemptLimit(long limit) {
        AttemptLimit.set(LkFfi::lk_session_builder_set_connect_attempt_limit, handle(), limit);
        return this;
    }

    /** Removes the limit set by {@link #connectAttemptLimit(long)}, so the session inherits the client's again. */
    public SessionBuilder clearConnectAttemptLimit() {
        AttemptLimit.clear(LkFfi::lk_session_builder_clear_connect_attempt_limit, handle());
        return this;
    }

    /** The connect attempt limit as set on this builder and as in force for the session it builds. */
    public AttemptLimit connectAttemptLimit() {
        return AttemptLimit.read(LkFfi::lk_session_builder_get_connect_attempt_limit, handle());
    }

    /** Builds the session; this builder is then freed and must not be reused. */
    public Session build() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outSession = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_builder_build(handle(), outSession, outErr);
            Ffi.check(st, outErr);
            return Session.fromHandle(Ffi.readPtr(outSession));
        } finally {
            close();
        }
    }
}
