package com.ezxlabs.lkrequest;

import java.util.List;

/**
 * Custom DNS resolver: implemented by the user; the client calls back to resolve host names when
 * establishing a connection (used by {@link ClientBuilder#dnsResolver}).
 *
 * <p>The callback runs on a native runtime thread, so the implementation must <b>return quickly and
 * not block</b>. Do not throw exceptions from the callback.
 */
public interface DnsResolver {

    /**
     * Resolves {@code host:port} and returns a list of socket-address strings (IPv4 such as
     * {@code "1.2.3.4:443"}, IPv6 such as {@code "[2606::1]:443"}). Returning {@code null} or an
     * empty list indicates resolution failure.
     */
    List<String> resolve(String host, int port);

    /**
     * Optional: returns the HTTPS record JSON for {@code host} (matching lkrequest's
     * {@code HttpsRecord}); returns {@code null} when there is no record (the default).
     */
    default String lookupHttps(String host) {
        return null;
    }
}
