package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.DnsResolverBinding;
import com.ezxlabs.lkrequest.internal.Json;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * {@link Client} builder: fluently configure fingerprint presets, TLS/certificates, DNS, timeouts,
 * limits, etc., then finish with {@link #build()}.
 *
 * <p>A successful {@code build()} also releases this builder (native does not take ownership of the
 * builder), so this object must not be reused after build.
 */
public final class ClientBuilder extends NativeHandle {

    /** Creates a client builder. */
    public ClientBuilder() {
        this(newHandle());
    }

    private ClientBuilder(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_client_builder_free(handle));
    }

    /** Loads the native library before allocating, so a builder can be the first call into lkrequest. */
    private static MemorySegment newHandle() {
        LkRequest.init();
        return LkFfi.lk_client_builder_new();
    }

    // ---------------- Fingerprint ----------------

    /** Fingerprint preset name (e.g. {@code "chrome_148"}); also removes a bundle loaded by {@link #presetJson}. */
    public ClientBuilder preset(String name) {
        Objects.requireNonNull(name, "name");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.cString(arena, name);
            Ffi.checkNoErr(LkFfi.lk_client_builder_set_preset(handle(), n),
                    "lk_client_builder_set_preset");
        }
        return this;
    }

    /** QUIC fingerprint profile (JSON). */
    public ClientBuilder quicProfileJson(String json) {
        Objects.requireNonNull(json, "json");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment j = Ffi.utf8(arena, json);
            Ffi.checkNoErr(LkFfi.lk_client_builder_set_quic_profile_json(handle(), j, j.byteSize()),
                    "lk_client_builder_set_quic_profile_json");
        }
        return this;
    }

    /** TLS session resumption configuration (JSON). */
    public ClientBuilder sessionResumptionJson(String json) {
        Objects.requireNonNull(json, "json");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment j = Ffi.utf8(arena, json);
            Ffi.checkNoErr(LkFfi.lk_client_builder_set_session_resumption_json(handle(), j, j.byteSize()),
                    "lk_client_builder_set_session_resumption_json");
        }
        return this;
    }

    /** Fingerprint randomization: {@code mode} selects the mode, {@code layers} is a bitwise mask of randomization layers to enable ({@code uint32} mask). */
    public ClientBuilder randomize(RandomizeMode mode, int layers) {
        Objects.requireNonNull(mode, "mode");
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_randomize(handle(), mode.code(), layers),
                "lk_client_builder_set_randomize");
        return this;
    }

    /** HTTP/2 fingerprint preset name (independent of the TLS preset). */
    public ClientBuilder h2Preset(String name) {
        Objects.requireNonNull(name, "name");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.cString(arena, name);
            Ffi.checkNoErr(LkFfi.lk_client_builder_set_h2_preset(handle(), n),
                    "lk_client_builder_set_h2_preset");
        }
        return this;
    }

    /**
     * Loads a complete profile bundle in place of the named {@link #preset}: the version-2 JSON document that
     * {@link LkPreset#exportJson} writes, holding every layer of the fingerprint with its runtime behaviour, edited or
     * not. Input is limited to 1 MiB and validated before it replaces anything; a rejected bundle throws
     * {@link LkException}, whose {@link LkException#presetError()} gives the reason and its JSON path, and leaves this
     * builder unchanged. Profiles set with {@link #tlsProfileJson}, {@link #h2ProfileJson} or
     * {@link #quicTlsProfileJson} still take precedence. Loading edited fields does not by itself make the traffic
     * match a real browser.
     *
     * @throws IllegalArgumentException if {@code json} is empty; use {@link #clearPresetBundle()} to remove a bundle
     */
    public ClientBuilder presetJson(String json) {
        Objects.requireNonNull(json, "json");
        requireNotEmpty(json);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment j = Ffi.utf8(arena, json);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            Ffi.check(LkFfi.lk_client_builder_set_preset_json(handle(), j, j.byteSize(), outErr), outErr);
        }
        return this;
    }

    /**
     * Loads a complete profile bundle from a file, as {@link #presetJson} does from a string. Only that file is read:
     * it is limited to 1 MiB, and the document cannot make the library read other files or the network. A file that
     * cannot be read throws {@link LkException} with {@link LkErrorCode#IO}.
     */
    public ClientBuilder presetFile(String path) {
        Objects.requireNonNull(path, "path");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment p = Ffi.utf8(arena, path);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            Ffi.check(LkFfi.lk_client_builder_set_preset_file(handle(), p, p.byteSize(), outErr), outErr);
        }
        return this;
    }

    /**
     * Removes a bundle loaded by {@link #presetJson} or {@link #presetFile}, so the named {@link #preset} applies again
     * ({@link #preset} removes it too). Profiles set for single layers stay.
     */
    public ClientBuilder clearPresetBundle() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outErr = Ffi.ptrSlot(arena);
            Ffi.check(LkFfi.lk_client_builder_set_preset_json(handle(), MemorySegment.NULL, 0, outErr), outErr);
        }
        return this;
    }

    /**
     * Replaces the TLS layer of the preset with a native TLS profile, the form {@link Client#fingerprintInfoJson()}
     * reports under {@code tls} and {@link TlsProfileExtraction#profileJson()} holds for a profile extracted from a
     * captured ClientHello. It takes precedence over {@link #preset} and {@link #presetJson} whichever is called
     * first, and leaves the other layers alone. Input is limited to 1 MiB and checked for structural validity; strict
     * ClientHello mirror templates are rejected.
     *
     * @throws LkException              with {@link LkErrorCode#INVALID_ARGUMENT} (native gives no reason) for a
     *                                  rejected profile; the previous one is kept
     * @throws IllegalArgumentException if {@code json} is empty; use {@link #clearTlsProfile()} to remove a profile
     */
    public ClientBuilder tlsProfileJson(String json) {
        return profileJson(json, LkFfi::lk_client_builder_set_tls_profile_json,
                "lk_client_builder_set_tls_profile_json");
    }

    /** Removes the profile set by {@link #tlsProfileJson}, so the preset's TLS layer applies again. */
    public ClientBuilder clearTlsProfile() {
        return clearProfile(LkFfi::lk_client_builder_set_tls_profile_json, "lk_client_builder_set_tls_profile_json");
    }

    /**
     * Replaces the HTTP/2 layer with a native HTTP/2 profile, the form {@link Client#fingerprintInfoJson()} reports
     * under {@code h2}. It holds data only (SETTINGS, windows, pseudo-header order, priorities) and runs with baseline
     * runtime behaviour, so a {@code behavior} field is rejected: use {@link #h2Preset} for a browser's complete
     * HTTP/2 behaviour. It takes precedence over {@link #h2Preset} and the preset whichever is called first, and
     * leaves header order and the other layers alone. Input is limited to 1 MiB and validated.
     *
     * @throws LkException              with {@link LkErrorCode#INVALID_ARGUMENT} (native gives no reason) for a
     *                                  rejected profile; the previous one is kept
     * @throws IllegalArgumentException if {@code json} is empty; use {@link #clearH2Profile()} to remove a profile
     */
    public ClientBuilder h2ProfileJson(String json) {
        return profileJson(json, LkFfi::lk_client_builder_set_h2_profile_json, "lk_client_builder_set_h2_profile_json");
    }

    /** Removes the profile set by {@link #h2ProfileJson}, so {@link #h2Preset}, or else the preset, applies again. */
    public ClientBuilder clearH2Profile() {
        return clearProfile(LkFfi::lk_client_builder_set_h2_profile_json, "lk_client_builder_set_h2_profile_json");
    }

    /**
     * Gives QUIC a TLS profile of its own, the form {@link Client#fingerprintInfoJson()} reports under
     * {@code quic_tls}; it must enable TLS 1.3. It neither enables HTTP/3 nor changes the TCP TLS profile or the QUIC
     * transport profile ({@link #quicProfileJson}), and takes precedence over the preset whichever is called first.
     * Input is limited to 1 MiB and validated. Needs a library built with {@code quic-h3}, as the bundled ones are.
     *
     * @throws LkException              with {@link LkErrorCode#INVALID_ARGUMENT} (native gives no reason) for a
     *                                  rejected profile; the previous one is kept
     * @throws IllegalArgumentException if {@code json} is empty; use {@link #clearQuicTlsProfile()} to remove a profile
     */
    public ClientBuilder quicTlsProfileJson(String json) {
        return profileJson(json, LkFfi::lk_client_builder_set_quic_tls_profile_json,
                "lk_client_builder_set_quic_tls_profile_json");
    }

    /**
     * Removes the profile set by {@link #quicTlsProfileJson}, and undoes {@link #useTcpTlsProfileForQuic()}, so QUIC
     * uses the preset's QUIC TLS profile again.
     */
    public ClientBuilder clearQuicTlsProfile() {
        return clearProfile(LkFfi::lk_client_builder_set_quic_tls_profile_json,
                "lk_client_builder_set_quic_tls_profile_json");
    }

    /**
     * Makes QUIC use the TCP TLS profile in force, even when the preset carries a separate QUIC TLS profile (upstream
     * {@code clear_quic_fingerprint}). {@link #quicTlsProfileJson} or {@link #clearQuicTlsProfile()} replaces this
     * choice. Needs a library built with {@code quic-h3}.
     */
    public ClientBuilder useTcpTlsProfileForQuic() {
        Ffi.checkNoErr(LkFfi.lk_client_builder_clear_quic_fingerprint(handle()),
                "lk_client_builder_clear_quic_fingerprint");
        return this;
    }

    /** TCP-layer JA4T fingerprint string. */
    public ClientBuilder tcpFingerprintJa4t(String ja4t) {
        Objects.requireNonNull(ja4t, "ja4t");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment j = Ffi.utf8(arena, ja4t);
            Ffi.checkNoErr(LkFfi.lk_client_builder_set_tcp_fingerprint_ja4t(handle(), j, j.byteSize()),
                    "lk_client_builder_set_tcp_fingerprint_ja4t");
        }
        return this;
    }

    // ---------------- TLS / Certificates ----------------

    /** Appends a PEM CA certificate file path. */
    public ClientBuilder addCaCertFile(String path) {
        Objects.requireNonNull(path, "path");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment p = Ffi.cString(arena, path);
            Ffi.checkNoErr(LkFfi.lk_client_builder_add_ca_cert_file(handle(), p),
                    "lk_client_builder_add_ca_cert_file");
        }
        return this;
    }

    /** Appends an in-memory PEM CA certificate. */
    public ClientBuilder addCaCertPem(byte[] pem) {
        Objects.requireNonNull(pem, "pem");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment d = Ffi.bytes(arena, pem);
            Ffi.checkNoErr(LkFfi.lk_client_builder_add_ca_cert_memory(handle(), d, d.byteSize()),
                    "lk_client_builder_add_ca_cert_memory");
        }
        return this;
    }

    /** Whether to use the system's native certificate store. */
    public ClientBuilder useNativeCerts(boolean enabled) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_use_native_certs(handle(), enabled),
                "lk_client_builder_set_use_native_certs");
        return this;
    }

    /** Whether to verify the server certificate (disabling is insecure; use with caution). */
    public ClientBuilder verify(boolean enabled) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_verify(handle(), enabled),
                "lk_client_builder_set_verify");
        return this;
    }

    /** ECH (Encrypted Client Hello) configuration. */
    public ClientBuilder echConfig(byte[] data) {
        Objects.requireNonNull(data, "data");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment d = Ffi.bytes(arena, data);
            Ffi.checkNoErr(LkFfi.lk_client_builder_set_ech_config(handle(), d, d.byteSize()),
                    "lk_client_builder_set_ech_config");
        }
        return this;
    }

    /** TLS keylog file path (for Wireshark decryption debugging). */
    public ClientBuilder keylogFile(String path) {
        Objects.requireNonNull(path, "path");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment p = Ffi.utf8(arena, path);
            Ffi.checkNoErr(LkFfi.lk_client_builder_set_keylog_file(handle(), p, p.byteSize()),
                    "lk_client_builder_set_keylog_file");
        }
        return this;
    }

    /**
     * Configures Trust Anchor Identifiers (TAI, draft-ietf-tls-trust-anchor-ids) negotiation on TLS 1.3 connections,
     * over TCP and QUIC: which IDs to advertise, and whether a request may reconnect once after the server listed the
     * trust anchors it can serve. It never changes which certificates are trusted. The default,
     * {@link TrustAnchorAdvertisement#PROFILE} with {@link TrustAnchorRecovery#DISABLED}, sends what the preset sends
     * and does nothing more.
     *
     * <p>{@link #build()} throws {@link LkException} with {@link LkErrorCode#INVALID_CONFIG} for a policy it cannot
     * honour: recovery needs certificate verification and rules out {@link #fallbackProxyToDirect}, and any other
     * policy than the default needs every TLS profile of the preset to carry the {@code trust_anchors} extension
     * (Chrome's do, Firefox's and Safari's do not) and rules out TLS synthesis ({@link RandomizeMode#RECOMBINE} or
     * {@link RandomizeMode#FULL} over the TLS layer); {@link RandomizeMode#EXTENSION_ORDER} is fine.
     */
    public ClientBuilder trustAnchorPolicy(TrustAnchorAdvertisement advertisement, TrustAnchorRecovery recovery) {
        Objects.requireNonNull(advertisement, "advertisement");
        Objects.requireNonNull(recovery, "recovery");
        String json = Json.object(Map.of("advertisement", advertisement.wire(), "recovery", recovery.wire()));
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment j = Ffi.utf8(arena, json);
            Ffi.checkNoErr(LkFfi.lk_client_builder_set_trust_anchor_policy_json(handle(), j, j.byteSize()),
                    "lk_client_builder_set_trust_anchor_policy_json");
        }
        return this;
    }

    /**
     * Binds the trust anchor ID {@code id} (hexadecimal, such as {@code 81fd5901}) to a root this client trusts — a
     * built-in root, or one added with {@link #addCaCertFile} or {@link #addCaCertPem} — named by its
     * {@link LkTrustAnchor#identity identity}. The binding is what {@link TrustAnchorAdvertisement#TRUSTED} and
     * {@link TrustAnchorRecovery#ONCE} know the root by; it adds no trust. Take the ID from the CA or the deployment
     * that assigned it: it is not derived from the certificate.
     *
     * <p>A malformed ID throws {@link LkException} at once; {@link #build()} throws one with
     * {@link LkErrorCode#INVALID_CONFIG} for a root this client does not trust, or for an ID bound to two roots.
     */
    public ClientBuilder addTrustAnchorBinding(String anchorIdentity, String id) {
        Objects.requireNonNull(anchorIdentity, "anchorIdentity");
        Objects.requireNonNull(id, "id");
        String json = Json.object(Map.of("anchor_identity", anchorIdentity, "id", id));
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment j = Ffi.utf8(arena, json);
            Ffi.checkNoErr(LkFfi.lk_client_builder_add_trust_anchor_binding_json(handle(), j, j.byteSize()),
                    "lk_client_builder_add_trust_anchor_binding_json");
        }
        return this;
    }

    /**
     * Whether TLS and QUIC sessions are cached so that new connections can resume them (enabled by default). Disabled,
     * every new connection makes a full handshake; pooled connections and the extensions the profile advertises are
     * unaffected, and enabling it cannot override a profile that disables resumption.
     */
    public ClientBuilder tlsSessionCache(boolean enabled) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_tls_session_cache_enabled(handle(), enabled),
                "lk_client_builder_set_tls_session_cache_enabled");
        return this;
    }

    /**
     * How long a cached TLS or QUIC session may be resumed, in place of the defaults: one hour for TLS 1.2, up to
     * seven days for TLS 1.3 and QUIC. A shorter lifetime set by the server and TLS 1.3's seven-day limit still apply,
     * {@link Duration#ZERO} caches nothing, and a TLS 1.2 renewal keeps the age of its original secret. It does not
     * enable a cache that {@link #tlsSessionCache} disabled.
     */
    public ClientBuilder tlsSessionCacheTtl(Duration ttl) {
        Objects.requireNonNull(ttl, "ttl");
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_tls_session_cache_ttl(handle(), ttl.toMillis()),
                "lk_client_builder_set_tls_session_cache_ttl");
        return this;
    }

    /** Restores the default session lifetimes, undoing {@link #tlsSessionCacheTtl}; {@link #tlsSessionCache} is unchanged. */
    public ClientBuilder resetTlsSessionCacheTtl() {
        Ffi.checkNoErr(LkFfi.lk_client_builder_reset_tls_session_cache_ttl(handle()),
                "lk_client_builder_reset_tls_session_cache_ttl");
        return this;
    }

    // ---------------- Headers ----------------

    /** Appends a default request header (automatically added to every request). */
    public ClientBuilder addDefaultHeader(String name, String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.utf8(arena, name);
            MemorySegment v = Ffi.utf8(arena, value);
            Ffi.checkNoErr(LkFfi.lk_client_builder_add_default_header(
                    handle(), n, n.byteSize(), v, v.byteSize()), "lk_client_builder_add_default_header");
        }
        return this;
    }

    /** Specifies a header's relative position in the request header order (fingerprint control). */
    public ClientBuilder addHeaderOrder(String name) {
        Objects.requireNonNull(name, "name");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.utf8(arena, name);
            Ffi.checkNoErr(LkFfi.lk_client_builder_add_header_order(handle(), n, n.byteSize()),
                    "lk_client_builder_add_header_order");
        }
        return this;
    }

    /** Specifies a header's relative position in the HTTP/3 request header order (fingerprint control). */
    public ClientBuilder h3HeaderOrder(String name) {
        Objects.requireNonNull(name, "name");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.utf8(arena, name);
            Ffi.checkNoErr(LkFfi.lk_client_builder_add_h3_header_order(handle(), n, n.byteSize()),
                    "lk_client_builder_add_h3_header_order");
        }
        return this;
    }

    /**
     * Whether HTTP/1.1 requests send header names in Title-Case ({@code Content-Type}, the default) or, when
     * {@code false}, in lowercase ({@code content-type}). Lowercase covers default and generated headers such as
     * {@code content-length} too, except {@code Host}, which stays capitalized. Neither mode keeps the spelling given
     * to {@link Request#header}; HTTP/2 and HTTP/3 always send lowercase names.
     */
    public ClientBuilder http1TitleCaseHeaders(boolean enabled) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_http1_title_case_headers(handle(), enabled),
                "lk_client_builder_set_http1_title_case_headers");
        return this;
    }

    /** Maximum number of response headers. */
    public ClientBuilder maxHeaderCount(long count) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_max_header_count(handle(), count),
                "lk_client_builder_set_max_header_count");
        return this;
    }

    /** Maximum size of a single response header (bytes). */
    public ClientBuilder maxHeaderSize(long size) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_max_header_size(handle(), size),
                "lk_client_builder_set_max_header_size");
        return this;
    }

    /** Maximum total size of all response headers (bytes). */
    public ClientBuilder maxHeadersTotalSize(long size) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_max_headers_total_size(handle(), size),
                "lk_client_builder_set_max_headers_total_size");
        return this;
    }

    /** Specifies a cookie's relative position within the Cookie header (fingerprint control). */
    public ClientBuilder addCookieOrder(String name) {
        Objects.requireNonNull(name, "name");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.utf8(arena, name);
            Ffi.checkNoErr(LkFfi.lk_client_builder_add_cookie_order(handle(), n, n.byteSize()),
                    "lk_client_builder_add_cookie_order");
        }
        return this;
    }

    // ---------------- DNS ----------------

    /** Selects a DNS resolution preset. */
    public ClientBuilder dns(DnsConfig config) {
        Objects.requireNonNull(config, "config");
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_dns(handle(), config.code()),
                "lk_client_builder_set_dns");
        return this;
    }

    /** Custom static DNS: comma-separated resolver server addresses. */
    public ClientBuilder dnsCustom(String addresses) {
        Objects.requireNonNull(addresses, "addresses");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment a = Ffi.utf8(arena, addresses);
            Ffi.checkNoErr(LkFfi.lk_client_builder_set_dns_custom(handle(), a, a.byteSize()),
                    "lk_client_builder_set_dns_custom");
        }
        return this;
    }

    /** Custom DNS resolver (callback); its upcall lifecycle is driven by native's destroy callback. */
    public ClientBuilder dnsResolver(DnsResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        DnsResolverBinding binding = DnsResolverBinding.install(resolver);
        try {
            Ffi.checkNoErr(LkFfi.lk_client_builder_set_dns_resolver(handle(), binding.struct()),
                    "lk_client_builder_set_dns_resolver");
        } catch (RuntimeException | Error e) {
            binding.release(); // native did not take ownership, unregister manually
            throw e;
        }
        return this;
    }

    // ---------------- Timeouts ----------------

    /**
     * Timeout for each address or HTTPS-record lookup by the built-in resolvers (5 seconds by default). A custom
     * {@link DnsResolver} is called synchronously and is not cut short. {@link #disableTimeoutDns()} removes it.
     */
    public ClientBuilder timeoutDns(Duration timeout) {
        return timeout(timeout, LkFfi::lk_client_builder_set_timeout_dns, "lk_client_builder_set_timeout_dns");
    }

    /** TCP connection timeout, connections to a proxy included (10 seconds by default). */
    public ClientBuilder timeoutTcpConnect(Duration timeout) {
        return timeout(timeout, LkFfi::lk_client_builder_set_timeout_tcp_connect,
                "lk_client_builder_set_timeout_tcp_connect");
    }

    /** TLS handshake timeout (10 seconds by default). */
    public ClientBuilder timeoutTlsHandshake(Duration timeout) {
        return timeout(timeout, LkFfi::lk_client_builder_set_timeout_tls_handshake,
                "lk_client_builder_set_timeout_tls_handshake");
    }

    /** QUIC handshake and HTTP/3 setup timeout (10 seconds by default). */
    public ClientBuilder timeoutQuicConnect(Duration timeout) {
        return timeout(timeout, LkFfi::lk_client_builder_set_timeout_quic_connect,
                "lk_client_builder_set_timeout_quic_connect");
    }

    /**
     * Timeout for uploading the request and receiving the complete response headers (30 seconds by default); despite
     * its name it is not limited to the first byte.
     */
    public ClientBuilder timeoutTtfb(Duration timeout) {
        return timeout(timeout, LkFfi::lk_client_builder_set_timeout_ttfb,
                "lk_client_builder_set_timeout_ttfb");
    }

    /**
     * Deadline for a whole request: connecting, uploading, redirects, retries and their backoff, and reading the body,
     * streaming bodies included (120 seconds by default). The phase timeouts still apply within it, and
     * {@link Request#timeout} overrides it for one request. {@link Duration#ZERO} times out at once: use
     * {@link #disableTimeoutTotal()} for server-sent events and other long-lived streams.
     */
    public ClientBuilder timeoutTotal(Duration timeout) {
        return timeout(timeout, LkFfi::lk_client_builder_set_timeout_total,
                "lk_client_builder_set_timeout_total");
    }

    /**
     * How long each read of a response body may wait for data, for buffered and streaming responses alike (disabled
     * by default). Time spent handling a chunk that arrived does not count against the next read, but does count
     * against the total timeout.
     */
    public ClientBuilder timeoutReadIdle(Duration timeout) {
        return timeout(timeout, LkFfi::lk_client_builder_set_timeout_read_idle,
                "lk_client_builder_set_timeout_read_idle");
    }

    /** Removes the DNS lookup deadline; a custom {@link DnsResolver} keeps its own. {@link #timeoutDns} sets it again. */
    public ClientBuilder disableTimeoutDns() {
        Ffi.checkNoErr(LkFfi.lk_client_builder_disable_timeout_dns(handle()), "lk_client_builder_disable_timeout_dns");
        return this;
    }

    /** Removes the TCP connection deadline, proxy connections included. {@link #timeoutTcpConnect} sets it again. */
    public ClientBuilder disableTimeoutTcpConnect() {
        Ffi.checkNoErr(LkFfi.lk_client_builder_disable_timeout_tcp_connect(handle()),
                "lk_client_builder_disable_timeout_tcp_connect");
        return this;
    }

    /** Removes the TLS handshake deadline. {@link #timeoutTlsHandshake} sets it again. */
    public ClientBuilder disableTimeoutTlsHandshake() {
        Ffi.checkNoErr(LkFfi.lk_client_builder_disable_timeout_tls_handshake(handle()),
                "lk_client_builder_disable_timeout_tls_handshake");
        return this;
    }

    /** Removes the QUIC handshake and HTTP/3 setup deadlines. {@link #timeoutQuicConnect} sets them again. */
    public ClientBuilder disableTimeoutQuicConnect() {
        Ffi.checkNoErr(LkFfi.lk_client_builder_disable_timeout_quic_connect(handle()),
                "lk_client_builder_disable_timeout_quic_connect");
        return this;
    }

    /** Removes the deadline for uploading the request and receiving the response headers. {@link #timeoutTtfb} sets it again. */
    public ClientBuilder disableTimeoutTtfb() {
        Ffi.checkNoErr(LkFfi.lk_client_builder_disable_timeout_ttfb(handle()), "lk_client_builder_disable_timeout_ttfb");
        return this;
    }

    /**
     * Removes the deadline for a whole request, for server-sent events and other long-lived streams; the phase
     * timeouts stay. {@link #timeoutTotal} sets it again.
     */
    public ClientBuilder disableTimeoutTotal() {
        Ffi.checkNoErr(LkFfi.lk_client_builder_disable_timeout_total(handle()),
                "lk_client_builder_disable_timeout_total");
        return this;
    }

    /** Removes the read-idle deadline set by {@link #timeoutReadIdle}; the total deadline is unchanged. */
    public ClientBuilder disableTimeoutReadIdle() {
        Ffi.checkNoErr(LkFfi.lk_client_builder_disable_timeout_read_idle(handle()),
                "lk_client_builder_disable_timeout_read_idle");
        return this;
    }

    /** Minimum transfer rate: considered stalled if below {@code bytesPerSec} for longer than {@code window}. */
    public ClientBuilder minTransferRate(long bytesPerSec, Duration window) {
        Objects.requireNonNull(window, "window");
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_min_transfer_rate(
                handle(), bytesPerSec, window.toMillis()), "lk_client_builder_set_min_transfer_rate");
        return this;
    }

    // ---------------- Limits / Behavior ----------------

    /** Maximum number of connections per session. */
    public ClientBuilder maxConnectionsPerSession(long max) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_max_connections_per_session(handle(), max),
                "lk_client_builder_set_max_connections_per_session");
        return this;
    }

    /** Maximum number of concurrent outstanding operations. */
    public ClientBuilder maxOutstandingOps(long max) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_max_outstanding_ops(handle(), max),
                "lk_client_builder_set_max_outstanding_ops");
        return this;
    }

    /** Maximum response body size (bytes). */
    public ClientBuilder maxResponseBodySize(long size) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_max_response_body_size(handle(), size),
                "lk_client_builder_set_max_response_body_size");
        return this;
    }

    /**
     * Caps how many times each request may be sent again while it recovers from a failure, after its pooled
     * connection closed for instance. The first submission and followed redirects do not count, so {@code 0} allows no
     * resend at all. It allows none either: a resend still needs {@link #retryOnConnectionClose}, a session retry
     * policy or another recovery to be permitted. Unset by default, which caps nothing; sessions and requests inherit
     * the limit and may only tighten it. See {@link AttemptLimit}.
     *
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    public ClientBuilder extraHttpAttemptLimit(long limit) {
        AttemptLimit.set(LkFfi::lk_client_builder_set_extra_http_attempt_limit, handle(), limit);
        return this;
    }

    /** Removes the limit set by {@link #extraHttpAttemptLimit(long)}. */
    public ClientBuilder clearExtraHttpAttemptLimit() {
        AttemptLimit.clear(LkFfi::lk_client_builder_clear_extra_http_attempt_limit, handle());
        return this;
    }

    /** The extra HTTP attempt limit as set on this builder. */
    public AttemptLimit extraHttpAttemptLimit() {
        return AttemptLimit.read(LkFfi::lk_client_builder_get_extra_http_attempt_limit, handle());
    }

    /**
     * Caps how many TCP and QUIC connections each request may start, failed starts and the loser of a TCP/QUIC race
     * included. Reusing a pooled connection, or waiting for one that another request is opening, starts none, so
     * {@code 0} confines a request to existing connections. A request that would need one more fails with
     * {@link LkErrorCode#RESOURCE_LIMIT_EXCEEDED}, and a finite limit also stops optional background probes. Unset by
     * default; sessions and requests inherit the limit and may only tighten it. See {@link AttemptLimit}.
     *
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    public ClientBuilder connectAttemptLimit(long limit) {
        AttemptLimit.set(LkFfi::lk_client_builder_set_connect_attempt_limit, handle(), limit);
        return this;
    }

    /** Removes the limit set by {@link #connectAttemptLimit(long)}. */
    public ClientBuilder clearConnectAttemptLimit() {
        AttemptLimit.clear(LkFfi::lk_client_builder_clear_connect_attempt_limit, handle());
        return this;
    }

    /** The connect attempt limit as set on this builder. */
    public AttemptLimit connectAttemptLimit() {
        return AttemptLimit.read(LkFfi::lk_client_builder_get_connect_attempt_limit, handle());
    }

    /** Whether to fall back to a direct connection when the proxy is unavailable. */
    public ClientBuilder fallbackProxyToDirect(boolean enabled) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_fallback_proxy_to_direct(handle(), enabled),
                "lk_client_builder_set_fallback_proxy_to_direct");
        return this;
    }

    /**
     * Outer-connection settings for {@code masque://} proxies (trust anchors, SNI, tunnel lifecycle); the settings
     * are copied. Independent of this builder's origin TLS settings such as {@link #verify}.
     */
    public ClientBuilder masque(MasqueConfig config) {
        Objects.requireNonNull(config, "config");
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_masque_config(handle(), config.ptr()),
                "lk_client_builder_set_masque_config");
        return this;
    }

    /**
     * Whether a request whose pooled connection closed before it was answered may be sent again on a new connection
     * (disabled by default). Requests that are not safe to replay still are not; {@link #extraHttpAttemptLimit} caps
     * how often.
     */
    public ClientBuilder retryOnConnectionClose(boolean enabled) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_retry_on_connection_close(handle(), enabled),
                "lk_client_builder_set_retry_on_connection_close");
        return this;
    }

    /** Disables HTTP/3. */
    public ClientBuilder disableHttp3() {
        Ffi.checkNoErr(LkFfi.lk_client_builder_disable_http3(handle()),
                "lk_client_builder_disable_http3");
        return this;
    }

    /** Whether a request may fall back to HTTP/1.1 when HTTP/2 fails (disabled by default). */
    public ClientBuilder fallbackH2ToH1(boolean enabled) {
        Ffi.checkNoErr(LkFfi.lk_client_builder_set_fallback_h2_to_h1(handle(), enabled),
                "lk_client_builder_set_fallback_h2_to_h1");
        return this;
    }

    /** Builds the client; this builder is then released and must not be reused. */
    public Client build() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outClient = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_client_builder_build(handle(), outClient, outErr);
            Ffi.check(st, outErr);
            return Client.fromHandle(Ffi.readPtr(outClient));
        } finally {
            close();
        }
    }

    /** Shared by all {@code set_timeout_*}: milliseconds argument + checkNoErr. */
    private ClientBuilder timeout(Duration timeout, TimeoutFn fn, String op) {
        Objects.requireNonNull(timeout, "timeout");
        Ffi.checkNoErr(fn.apply(handle(), timeout.toMillis()), op);
        return this;
    }

    @FunctionalInterface
    private interface TimeoutFn {
        int apply(MemorySegment builder, long timeoutMs);
    }

    /** Shared by the single-layer profile setters: copies the JSON and checks the status (native gives no reason). */
    private ClientBuilder profileJson(String json, ProfileFn fn, String op) {
        Objects.requireNonNull(json, "json");
        requireNotEmpty(json);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment j = Ffi.utf8(arena, json);
            Ffi.checkNoErr(fn.apply(handle(), j, j.byteSize()), op);
        }
        return this;
    }

    /** Shared by the single-layer profile clears: NULL / 0 tells native to remove the override. */
    private ClientBuilder clearProfile(ProfileFn fn, String op) {
        Ffi.checkNoErr(fn.apply(handle(), MemorySegment.NULL, 0), op);
        return this;
    }

    /**
     * Rejects an empty document. {@link Ffi#utf8} passes an empty string as NULL / 0, which the profile setters read
     * as "remove the override"; removing is what the {@code clear*} methods are for.
     */
    private static void requireNotEmpty(String json) {
        if (json.isEmpty()) {
            throw new IllegalArgumentException("json must not be empty");
        }
    }

    @FunctionalInterface
    private interface ProfileFn {
        int apply(MemorySegment builder, MemorySegment json, long jsonLen);
    }
}
