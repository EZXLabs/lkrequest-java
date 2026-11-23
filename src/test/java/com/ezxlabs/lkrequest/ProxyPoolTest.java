package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Native tests for the {@code ProxyPool} proxy pool: only covers build/capacity/mark-bad
 * paths that do not require a real proxy connection.
 *
 * <p>{@code acquire} lending out a proxy involves a real connection and needs a reachable
 * proxy service, so it is not covered here.
 */
class ProxyPoolTest {

    /** Builds the proxy pool: after setting proxies and rotation strategy, build succeeds and maxConcurrent reflects the config (positive). */
    @Test
    void builderBuildsPoolWithMaxConcurrent() {
        NativeSupport.assumeNativeLoaded();
        try (ProxyPool pool = new ProxyPoolBuilder()
                .addProxy("http://127.0.0.1:18080")
                .addProxy("http://127.0.0.1:18081")
                .maxProxies(4)
                .rotation(RotationStrategy.ROUND_ROBIN)
                .build()) {
            assertNotNull(pool);
            assertTrue(pool.maxConcurrent() > 0,
                    () -> "maxConcurrent should be positive, actual=" + pool.maxConcurrent());
        }
    }

    /**
     * Mark bad by proxy identity: marking an added proxy by its identity (not its URL) does not throw.
     * That the mark actually takes effect is covered by {@code ProxyConfigTest#markBadByIdentityTakesEffect}.
     */
    @Test
    void markBadByIdentityNoThrow() {
        NativeSupport.assumeNativeLoaded();
        try (ProxyConfig proxy = ProxyConfig.parse("http://127.0.0.1:18080");
             ProxyPool pool = new ProxyPoolBuilder()
                     .addProxy("http://127.0.0.1:18080")
                     .build()) {
            pool.markBad(proxy.identity());
        }
    }
}
