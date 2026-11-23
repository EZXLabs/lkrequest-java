package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for the custom DNS resolver (upcall). */
class DnsResolverTest {

    /** A resolver that delegates to the system resolver and counts invocations. */
    private static final class SystemResolver implements DnsResolver {
        final AtomicInteger calls = new AtomicInteger();

        @Override
        public List<String> resolve(String host, int port) {
            calls.incrementAndGet();
            try {
                InetAddress[] addrs = InetAddress.getAllByName(host);
                List<String> out = new ArrayList<>(addrs.length);
                for (InetAddress a : addrs) {
                    String ip = a.getHostAddress();
                    int pct = ip.indexOf('%'); // strip the IPv6 scope id
                    if (pct >= 0) {
                        ip = ip.substring(0, pct);
                    }
                    out.add(ip.contains(":") ? "[" + ip + "]:" + port : ip + ":" + port);
                }
                return out;
            } catch (UnknownHostException e) {
                return null;
            }
        }
    }

    /** Sends a request after setting a custom resolver: expects 200 and the resolver actually being called back. */
    @Test
    void customResolverIsUsed() {
        NativeSupport.assumeNetwork();
        SystemResolver resolver = new SystemResolver();
        try (Client client = new ClientBuilder()
                .preset("chrome_148")
                .dnsResolver(resolver)
                .build();
             Session session = client.newSession();
             Response resp = session.get("https://example.com/").send()) {
            assertEquals(200, resp.status());
            assertTrue(resolver.calls.get() >= 1, "the custom resolver should be called back at least once");
        }
    }

    /** Lifecycle: build a client with a resolver and close it; the destroy-driven cleanup must not crash. */
    @Test
    void resolverBindingLifecycleNoCrash() {
        NativeSupport.assumeNativeLoaded();
        DnsResolver resolver = (host, port) -> List.of("127.0.0.1:" + port);
        try (Client client = new ClientBuilder().dnsResolver(resolver).build()) {
            assertNotNull(client);
        }
    }
}
