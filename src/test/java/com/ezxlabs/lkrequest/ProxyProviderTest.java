package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Proxy {@link ProxyProvider} (upcall) test: verifies the Java provider is consumed by native callbacks. No real proxy connection required.
 */
class ProxyProviderTest {

    /** Provider that round-robins a fixed list and records how many times it is called back. */
    private static final class ListProvider implements ProxyProvider {
        private final List<String> urls;
        private final AtomicInteger calls = new AtomicInteger();
        private int idx;

        ListProvider(List<String> urls) {
            this.urls = urls;
        }

        @Override
        public synchronized String nextProxy() {
            calls.incrementAndGet();
            String url = urls.get(idx % urls.size());
            idx++;
            return url;
        }

        @Override
        public long size() {
            return urls.size();
        }
    }

    /** The provider is called back when a proxy is acquired, and the borrowed URL comes from the provider list. */
    @Test
    @Timeout(15)
    void providerConsultedOnAcquire() {
        NativeSupport.assumeNativeLoaded();
        List<String> urls = List.of("http://127.0.0.1:18080", "http://127.0.0.1:18081");
        ListProvider provider = new ListProvider(urls);
        try (ProxyPool pool = new ProxyPoolBuilder()
                .provider(provider)
                .maxProxies(4)
                .build();
             ProxyGuard guard = pool.acquire()) {
            assertTrue(urls.contains(guard.url()), () -> "borrowed proxy is not in the list: " + guard.url());
            assertTrue(provider.calls.get() >= 1, "provider should be called back at least once");
        }
    }

    /** The session pool also accepts a provider: it builds fine once set and its capacity matches the configuration. */
    @Test
    @Timeout(15)
    void sessionPoolAcceptsProvider() {
        NativeSupport.assumeNativeLoaded();
        ListProvider provider = new ListProvider(List.of("http://127.0.0.1:18080"));
        try (Client client = Client.createDefault();
             SessionPool pool = new SessionPoolBuilder(client)
                     .provider(provider)
                     .maxSessions(1)
                     .build()) {
            assertEquals(1, pool.stats().max());
        }
    }
}
