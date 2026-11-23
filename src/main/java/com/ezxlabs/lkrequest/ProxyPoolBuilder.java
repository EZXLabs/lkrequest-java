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
 * Builder for {@link ProxyPool}: chain-configure proxies, capacity, rotation, health checks, etc., then {@link #build()}.
 *
 * <p>On a successful {@code build()} this builder is also freed (native does not take ownership of the builder),
 * so this object must not be reused after build.
 */
public final class ProxyPoolBuilder extends NativeHandle {

    /** Creates a proxy pool builder. */
    public ProxyPoolBuilder() {
        this(newHandle());
    }

    private ProxyPoolBuilder(MemorySegment handle) {
        super(handle, () -> LkFfi.lk_proxy_pool_builder_free(handle));
    }

    /** Loads the native library before allocating, so a builder can be the first call into lkrequest. */
    private static MemorySegment newHandle() {
        LkRequest.init();
        return LkFfi.lk_proxy_pool_builder_new();
    }

    /** Appends a single proxy URL. */
    public ProxyPoolBuilder addProxy(String url) {
        Objects.requireNonNull(url, "url");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment u = Ffi.utf8(arena, url);
            int st = LkFfi.lk_proxy_pool_builder_add_proxy(handle(), u, u.byteSize());
            Ffi.checkNoErr(st, "lk_proxy_pool_builder_add_proxy");
        }
        return this;
    }

    /** Appends a proxy from a {@link ProxyConfig}, for credentials a URL cannot express; the config is copied. */
    public ProxyPoolBuilder addProxy(ProxyConfig config) {
        Objects.requireNonNull(config, "config");
        Ffi.checkNoErr(LkFfi.lk_proxy_pool_builder_add_proxy_config(handle(), config.ptr()),
                "lk_proxy_pool_builder_add_proxy_config");
        return this;
    }

    /** Appends proxy URLs in bulk (one by one). */
    public ProxyPoolBuilder addProxies(List<String> urls) {
        Objects.requireNonNull(urls, "urls");
        for (String url : urls) {
            addProxy(url);
        }
        return this;
    }

    /** Maximum number of proxies in the pool. */
    public ProxyPoolBuilder maxProxies(long n) {
        int st = LkFfi.lk_proxy_pool_builder_set_max_proxies(handle(), n);
        Ffi.checkNoErr(st, "lk_proxy_pool_builder_set_max_proxies");
        return this;
    }

    /** Proxy rotation strategy. */
    public ProxyPoolBuilder rotation(RotationStrategy strategy) {
        Objects.requireNonNull(strategy, "strategy");
        int st = LkFfi.lk_proxy_pool_builder_set_rotation(handle(), strategy.code());
        Ffi.checkNoErr(st, "lk_proxy_pool_builder_set_rotation");
        return this;
    }

    /** Active health check: periodically probes {@code host:port}. */
    public ProxyPoolBuilder healthCheck(String host, int port, Duration interval, Duration timeout) {
        Objects.requireNonNull(host, "host");
        Objects.requireNonNull(interval, "interval");
        Objects.requireNonNull(timeout, "timeout");
        if (port < 0 || port > 0xFFFF) {
            throw new IllegalArgumentException("port out of range 0-65535: " + port);
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment h = Ffi.utf8(arena, host);
            int st = LkFfi.lk_proxy_pool_builder_set_health_check(
                    handle(), h, h.byteSize(), (short) port, interval.toMillis(), timeout.toMillis());
            Ffi.checkNoErr(st, "lk_proxy_pool_builder_set_health_check");
        }
        return this;
    }

    /**
     * Enables a real CONNECT-UDP probe for {@code masque://} proxies during health checks, verifying the proxy with
     * these settings (copied). Without it the checker skips MASQUE proxies. Requires {@link #healthCheck}, in either
     * order; {@link #build()} rejects it otherwise.
     */
    public ProxyPoolBuilder masqueTunnelProbe(MasqueConfig config) {
        Objects.requireNonNull(config, "config");
        Ffi.checkNoErr(LkFfi.lk_proxy_pool_builder_set_masque_tunnel_probe(handle(), config.ptr()),
                "lk_proxy_pool_builder_set_masque_tunnel_probe");
        return this;
    }

    /** Bad-proxy circuit-breaker policy: cool down after failures reach the threshold within the window, and evict once the max cooldown rounds are exceeded. */
    public ProxyPoolBuilder badProxyConfig(int failureThreshold, Duration window,
                                           Duration cooldown, int maxCooldowns) {
        Objects.requireNonNull(window, "window");
        Objects.requireNonNull(cooldown, "cooldown");
        int st = LkFfi.lk_proxy_pool_builder_set_bad_proxy_config(
                handle(), failureThreshold, window.toMillis(), cooldown.toMillis(), maxCooldowns);
        Ffi.checkNoErr(st, "lk_proxy_pool_builder_set_bad_proxy_config");
        return this;
    }

    /** Proxy prefetch buffer capacity. */
    public ProxyPoolBuilder proxyBuffer(long capacity) {
        int st = LkFfi.lk_proxy_pool_builder_set_proxy_buffer(handle(), capacity);
        Ffi.checkNoErr(st, "lk_proxy_pool_builder_set_proxy_buffer");
        return this;
    }

    /** Sets the proxy source {@link ProxyProvider}; its upcall lifecycle is driven by native's destroy callback. */
    public ProxyPoolBuilder provider(ProxyProvider provider) {
        Objects.requireNonNull(provider, "provider");
        ProxyProviderBinding binding = ProxyProviderBinding.install(provider);
        try {
            int st = LkFfi.lk_proxy_pool_builder_set_provider(handle(), binding.struct());
            Ffi.checkNoErr(st, "lk_proxy_pool_builder_set_provider");
        } catch (RuntimeException | Error e) {
            binding.release(); // native did not take ownership; unregister manually
            throw e;
        }
        return this;
    }

    /** Builds the proxy pool; this builder is freed immediately afterward and must not be reused. */
    public ProxyPool build() {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outPool = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_proxy_pool_builder_build(handle(), outPool, outErr);
            Ffi.check(st, outErr);
            return new ProxyPool(Ffi.readPtr(outPool));
        } finally {
            close();
        }
    }
}
