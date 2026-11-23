package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.ffi.lk_socks5_udp_probe_config_t;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * HTTP client that holds shared resources such as the connection pool and TLS/fingerprint
 * configuration; thread-safe and reusable across threads.
 *
 * <p>Typical usage: create a single {@code Client} per process and derive several {@link Session}s
 * from it. Close it with try-with-resources when done, or let GC release it as a fallback.
 */
public final class Client extends NativeHandle {

    private Client(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_client_free(handle));
    }

    /** Creates a client with the default configuration. */
    public static Client createDefault() {
        LkRequest.init();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outClient = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_client_new_default(outClient, outErr);
            Ffi.check(status, outErr);
            return new Client(Ffi.readPtr(outClient));
        }
    }

    /**
     * Creates a client using the given fingerprint preset (e.g. {@code "chrome"}).
     *
     * @param preset the preset name; see the native preset list for available values
     */
    public static Client create(String preset) {
        Objects.requireNonNull(preset, "preset");
        LkRequest.init();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment presetSeg = Ffi.cString(arena, preset);
            MemorySegment outClient = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int status = LkFfi.lk_client_new(presetSeg, outClient, outErr);
            Ffi.check(status, outErr);
            return new Client(Ffi.readPtr(outClient));
        }
    }

    /** Creates a client builder for fine-grained configuration of fingerprint/TLS/DNS/timeout, etc. */
    public static ClientBuilder builder() {
        LkRequest.init();
        return new ClientBuilder();
    }

    /** Package-internal factory: wraps a raw handle produced by the builder into a Client. */
    static Client fromHandle(MemorySegment handle) {
        return new Client(handle);
    }

    /** Creates a new session based on this client. */
    public Session newSession() {
        return Session.create(this);
    }

    /**
     * Synchronously probes a SOCKS5 proxy for UDP support, returning a {@link Socks5UdpProbeReport report}.
     *
     * <p>Blocking call (up to {@code config.timeout()}). Close the report when done.
     */
    public Socks5UdpProbeReport socks5UdpProbe(String proxyUrl, Socks5UdpProbeConfig config) {
        Objects.requireNonNull(proxyUrl, "proxyUrl");
        Objects.requireNonNull(config, "config");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment proxy = Ffi.utf8(arena, proxyUrl);
            MemorySegment cfg = marshalProbeConfig(arena, config);
            MemorySegment outReport = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_socks5_udp_probe(handle(), proxy, proxy.byteSize(), cfg, outReport, outErr);
            Ffi.check(st, outErr);
            return new Socks5UdpProbeReport(Ffi.readPtr(outReport));
        }
    }

    /**
     * Asynchronously probes a SOCKS5 proxy for UDP support, returning a future immediately without
     * blocking the calling thread. Calling {@link CompletableFuture#cancel(boolean) cancel} on the
     * returned future propagates to native to abort the probe. Close the report when done.
     */
    public CompletableFuture<Socks5UdpProbeReport> socks5UdpProbeAsync(String proxyUrl, Socks5UdpProbeConfig config) {
        Objects.requireNonNull(proxyUrl, "proxyUrl");
        Objects.requireNonNull(config, "config");
        Op op;
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment proxy = Ffi.utf8(arena, proxyUrl);
            MemorySegment cfg = marshalProbeConfig(arena, config);
            MemorySegment outOp = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_socks5_udp_probe_async(handle(), proxy, proxy.byteSize(), cfg, outOp, outErr);
            Ffi.check(st, outErr);
            op = new Op(Ffi.readPtr(outOp));
        }
        return op.toFuture(Client::takeProbeReport);
    }

    /** Marshals a {@link Socks5UdpProbeConfig} into a zero-initialized native config struct (unset DNS fields stay NULL/0). */
    private static MemorySegment marshalProbeConfig(Arena arena, Socks5UdpProbeConfig config) {
        MemorySegment cfg = lk_socks5_udp_probe_config_t.allocate(arena);
        lk_socks5_udp_probe_config_t.mode(cfg, config.mode().code());
        lk_socks5_udp_probe_config_t.timeout_ms(cfg, config.timeout().toMillis());
        if (config.dnsServerAddr() != null) {
            MemorySegment a = Ffi.utf8(arena, config.dnsServerAddr());
            lk_socks5_udp_probe_config_t.dns_server_addr_ptr(cfg, a);
            lk_socks5_udp_probe_config_t.dns_server_addr_len(cfg, a.byteSize());
        }
        if (config.dnsServerHost() != null) {
            MemorySegment h = Ffi.utf8(arena, config.dnsServerHost());
            lk_socks5_udp_probe_config_t.dns_server_host_ptr(cfg, h);
            lk_socks5_udp_probe_config_t.dns_server_host_len(cfg, h.byteSize());
        }
        if (config.dnsQuery() != null) {
            MemorySegment q = Ffi.utf8(arena, config.dnsQuery());
            lk_socks5_udp_probe_config_t.dns_query_ptr(cfg, q);
            lk_socks5_udp_probe_config_t.dns_query_len(cfg, q.byteSize());
        }
        return cfg;
    }

    /** OK-branch result extraction: takes the probe report from the op and wraps it as a {@link Socks5UdpProbeReport}. */
    private static Socks5UdpProbeReport takeProbeReport(Op op) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outReport = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_op_take_socks5_udp_probe_report(op.ptr(), outReport, outErr);
            Ffi.check(st, outErr);
            return new Socks5UdpProbeReport(Ffi.readPtr(outReport));
        }
    }

    /** Detailed info (JSON) about the currently active fingerprint, for verifying/debugging the fingerprint actually in use. */
    public String fingerprintInfoJson() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPtr = Ffi.ptrSlot(arena);
            MemorySegment outLen = Ffi.lenSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_client_fingerprint_info_json(handle(), outPtr, outLen, outErr);
            Ffi.check(st, outErr);
            return Ffi.utf8String(Ffi.readPtr(outPtr), Ffi.readLen(outLen));
        }
    }

    /** The extra HTTP attempt limit this client sets for its requests; see {@link ClientBuilder#extraHttpAttemptLimit(long)}. */
    public AttemptLimit extraHttpAttemptLimit() {
        return AttemptLimit.read(LkFfi::lk_client_get_extra_http_attempt_limit, handle());
    }

    /** The connect attempt limit this client sets for its requests; see {@link ClientBuilder#connectAttemptLimit(long)}. */
    public AttemptLimit connectAttemptLimit() {
        return AttemptLimit.read(LkFfi::lk_client_get_connect_attempt_limit, handle());
    }

    /**
     * Clones an independent client handle: it shares the same underlying resources (connection pool /
     * TLS and fingerprint configuration) but has an independent lifecycle; each handle is released via
     * its own {@link #close()} (the underlying resource is reclaimed by reference counting).
     */
    public Client duplicate() {
        MemorySegment h = LkFfi.lk_client_clone(handle());
        if (h == null || h.address() == 0) {
            throw new LkException("lk_client_clone returned a null pointer",
                    LkErrorCode.UNKNOWN.code(), LkPhase.NONE.code(), false, -1, null);
        }
        return new Client(h);
    }

    /** Package-internal access: the raw native pointer. */
    MemorySegment ptr() {
        return handle();
    }
}
