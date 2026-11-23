package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;

/**
 * A parsed proxy with structured credentials, for credentials a proxy URL cannot express.
 *
 * <p>Parse a URL with {@link #parse}, optionally replace its credentials, then hand it to
 * {@link SessionBuilder#proxy(ProxyConfig)} or {@link ProxyPoolBuilder#addProxy(ProxyConfig)}. Consumers copy the
 * configuration, so this object stays owned by the caller and must still be closed; one instance may feed several
 * builders.
 *
 * <p>{@link #identity()} is the key a {@link ProxyPool} tracks the proxy under, and the value
 * {@link ProxyPool#markBad(String)} expects.
 */
public final class ProxyConfig extends NativeHandle {

    private ProxyConfig(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_proxy_config_free(handle));
    }

    /**
     * Parses a proxy URL: {@code http}, {@code https}, {@code socks5} and {@code socks5h}, plus {@code masque}
     * (RFC 9298 CONNECT-UDP, port 443 by default) when the native library was built with the {@code masque} feature.
     * {@code https} is an alias of {@code http} that only changes the default port to 443 (the hop to the proxy is
     * not TLS), so {@link #url()} renders it as {@code http://}.
     *
     * @throws LkException if the URL is malformed or its scheme is unsupported
     */
    public static ProxyConfig parse(String url) {
        Objects.requireNonNull(url, "url");
        LkRequest.init();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            MemorySegment out = Ffi.ptrSlot(arena);
            // The native side drops error details here; name the likely causes instead of echoing the URL,
            // which may carry credentials
            Ffi.checkNoErr(LkFfi.lk_proxy_config_parse(u, u.byteSize(), out),
                    "lk_proxy_config_parse (malformed URL, unsupported scheme,"
                            + " or masque:// on a library built without the masque feature)");
            return new ProxyConfig(Ffi.readPtr(out));
        }
    }

    /** Replaces the credentials with a username/password pair ({@code Basic} on HTTP proxies, RFC 1929 on SOCKS5). */
    public ProxyConfig userPass(String username, String password) {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(password, "password");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, username);
            MemorySegment p = Ffi.utf8(arena, password);
            Ffi.checkNoErr(LkFfi.lk_proxy_config_set_user_pass(handle(), u, u.byteSize(), p, p.byteSize()),
                    "lk_proxy_config_set_user_pass");
        }
        return this;
    }

    /**
     * Authenticates with a static HTTP auth-scheme and already-encoded credentials, e.g.
     * {@code ("Preshared", "<psk>")} or {@code ("PrivateToken", "token=<b64>")}.
     *
     * <p>These credentials have no URL form, so they never appear in {@link #url()}.
     *
     * @throws LkException if this is a SOCKS5 proxy, whose handshake has no header to carry them
     */
    public ProxyConfig httpAuth(String scheme, String credentials) {
        Objects.requireNonNull(scheme, "scheme");
        Objects.requireNonNull(credentials, "credentials");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment s = Ffi.utf8(arena, scheme);
            MemorySegment c = Ffi.utf8(arena, credentials);
            Ffi.checkNoErr(LkFfi.lk_proxy_config_set_http_auth(handle(), s, s.byteSize(), c, c.byteSize()),
                    "lk_proxy_config_set_http_auth (SOCKS5 proxies cannot carry header credentials)");
        }
        return this;
    }

    /** Selects which header carries HTTP-based credentials; defaults to {@link ProxyAuthHeader#PROXY_AUTHORIZATION}. */
    public ProxyConfig authHeader(ProxyAuthHeader header) {
        Objects.requireNonNull(header, "header");
        Ffi.checkNoErr(LkFfi.lk_proxy_config_set_auth_header(handle(), header.code()),
                "lk_proxy_config_set_auth_header");
        return this;
    }

    /** URL rendering, {@code scheme://[user:pass@]host:port}; credentials set with {@link #httpAuth} are omitted. */
    public String url() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            Ffi.checkNoErr(LkFfi.lk_proxy_config_url(handle(), outPtr, outLen), "lk_proxy_config_url");
            return Ffi.utf8String(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /**
     * The opaque key a proxy pool tracks this proxy under (cooldown and blacklisting); never contains passwords or
     * encoded credentials. Its format may change between native library versions, so do not persist it.
     */
    public String identity() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            Ffi.checkNoErr(LkFfi.lk_proxy_config_identity(handle(), outPtr, outLen), "lk_proxy_config_identity");
            return Ffi.utf8String(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /** Package-private access: the raw native pointer (throws {@link IllegalStateException} if already closed). */
    MemorySegment ptr() {
        return handle();
    }
}
