package com.ezxlabs.lkrequest;

/**
 * Proxy source: implemented by the user; the pool calls back on demand to fetch the next proxy URL
 * (used by {@link ProxyPoolBuilder#provider} / {@link SessionPoolBuilder#provider}).
 *
 * <p>The callback runs on a native runtime thread, so the implementation must <b>return quickly and
 * not block</b> (do not issue network calls, contend for locks, or wait on other FFI calls inside
 * it); the data should be prepared in advance (e.g. an in-memory URL list + an atomic cursor). Do
 * not throw from the callback.
 */
public interface ProxyProvider {

    /**
     * Returns the next proxy URL, or {@code null} when none is available; the pool then asks again shortly instead of
     * handing out a lease without a proxy.
     */
    String nextProxy();

    /** Total number of known proxies; dynamic sources may return 0. Defaults to 0. */
    default long size() {
        return 0;
    }

    /** Whether proxies are generated dynamically (rather than from a fixed list). Defaults to {@code false}. */
    default boolean isDynamic() {
        return false;
    }
}
