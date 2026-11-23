package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.NativeHandle;
import com.ezxlabs.lkrequest.internal.ProxyProviderBinding;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * {@link SessionPool} builder: fluently configure proxies, capacity, rotation, health checks, and
 * more, then call {@link #build()}.
 *
 * <p>A successful {@code build()} also releases this builder (native does not take ownership of the
 * builder), so this object cannot be reused after build.
 */
public final class SessionPoolBuilder extends NativeHandle {

    /** Creates a session pool builder from the given client; sessions in the pool share that client's fingerprint and configuration. */
    public SessionPoolBuilder(Client client) {
        this(LkFfi.lk_session_pool_builder_new(Objects.requireNonNull(client, "client").ptr()));
    }

    private SessionPoolBuilder(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_session_pool_builder_free(handle));
    }

    /** Appends a single proxy URL. */
    public SessionPoolBuilder addProxy(String url) {
        Objects.requireNonNull(url, "url");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            int st = LkFfi.lk_session_pool_builder_add_proxy(handle(), u, u.byteSize());
            Ffi.checkNoErr(st, "lk_session_pool_builder_add_proxy");
        }
        return this;
    }

    /** Appends multiple proxy URLs in bulk (added one by one). */
    public SessionPoolBuilder addProxies(List<String> urls) {
        Objects.requireNonNull(urls, "urls");
        for (String url : urls) {
            addProxy(url);
        }
        return this;
    }

    /** Maximum number of sessions in the pool. */
    public SessionPoolBuilder maxSessions(long n) {
        int st = LkFfi.lk_session_pool_builder_set_max_sessions(handle(), n);
        Ffi.checkNoErr(st, "lk_session_pool_builder_set_max_sessions");
        return this;
    }

    /** Idle session reclaim timeout. */
    public SessionPoolBuilder idleTimeout(Duration timeout) {
        Objects.requireNonNull(timeout, "timeout");
        int st = LkFfi.lk_session_pool_builder_set_idle_timeout(handle(), timeout.toMillis());
        Ffi.checkNoErr(st, "lk_session_pool_builder_set_idle_timeout");
        return this;
    }

    /** Proxy rotation strategy. */
    public SessionPoolBuilder rotation(RotationStrategy strategy) {
        Objects.requireNonNull(strategy, "strategy");
        int st = LkFfi.lk_session_pool_builder_set_rotation(handle(), strategy.code());
        Ffi.checkNoErr(st, "lk_session_pool_builder_set_rotation");
        return this;
    }

    /** Active health check: periodically probes {@code host:port}. */
    public SessionPoolBuilder healthCheck(String host, int port, Duration interval, Duration timeout) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(timeout, "timeout");
        if (port < 0 || port > 0xFFFF) {
            throw new IllegalArgumentException("port out of range 0-65535: " + port);
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment h = Ffi.utf8(arena, host);
            int st = LkFfi.lk_session_pool_builder_set_health_check(
                    handle(), h, h.byteSize(), (short) port, interval.toMillis(), timeout.toMillis());
            Ffi.checkNoErr(st, "lk_session_pool_builder_set_health_check");
        }
        return this;
    }

    /**
     * Enables a real CONNECT-UDP probe for {@code masque://} proxies during health checks, verifying the proxy with
     * these settings (copied). Without it the checker skips MASQUE proxies. Requires {@link #healthCheck}, in either
     * order; {@link #build()} rejects it otherwise.
     */
    public SessionPoolBuilder masqueTunnelProbe(MasqueConfig config) {
        Objects.requireNonNull(config, "config");
        Ffi.checkNoErr(LkFfi.lk_session_pool_builder_set_masque_tunnel_probe(handle(), config.ptr()),
                "lk_session_pool_builder_set_masque_tunnel_probe");
        return this;
    }

    /** Bad-proxy circuit-breaker policy: cool down after failures reach the threshold within the window, and evict once the maximum number of cooldown rounds is exceeded. */
    public SessionPoolBuilder badProxyConfig(int failureThreshold, Duration window,
                                             Duration cooldown, int maxCooldowns) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(cooldown, "cooldown");
        int st = LkFfi.lk_session_pool_builder_set_bad_proxy_config(
                handle(), failureThreshold, window.toMillis(), cooldown.toMillis(), maxCooldowns);
        Ffi.checkNoErr(st, "lk_session_pool_builder_set_bad_proxy_config");
        return this;
    }

    /** Proxy prefetch buffer capacity. */
    public SessionPoolBuilder proxyBuffer(long capacity) {
        int st = LkFfi.lk_session_pool_builder_set_proxy_buffer(handle(), capacity);
        Ffi.checkNoErr(st, "lk_session_pool_builder_set_proxy_buffer");
        return this;
    }

    /** Sets the proxy source {@link ProxyProvider}; its upcall lifecycle is driven by the native destroy callback. */
    public SessionPoolBuilder provider(ProxyProvider provider) {
        Objects.requireNonNull(provider, "provider");
        ProxyProviderBinding binding = ProxyProviderBinding.install(provider);
        try {
            int st = LkFfi.lk_session_pool_builder_set_provider(handle(), binding.struct());
            Ffi.checkNoErr(st, "lk_session_pool_builder_set_provider");
        } catch (RuntimeException | Error e) {
            binding.release(); // native did not take ownership, unregister manually
            throw e;
        }
        return this;
    }

    /** Builds the session pool; this builder is released immediately and cannot be reused. */
    public SessionPool build() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPool = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_session_pool_builder_build(handle(), outPool, outErr);
            Ffi.check(st, outErr);
            return new SessionPool(Ffi.readPtr(outPool));
        } finally {
            close();
        }
    }
}
