package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.EnumSet;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SOCKS5 UDP probe tests. */
class Socks5UdpProbeTest {

    /** Config factories: associateOnly / dnsRoundTrip fields are correct. */
    @Test
    void configFactories() {
        Socks5UdpProbeConfig a = Socks5UdpProbeConfig.associateOnly(Duration.ofSeconds(1));
        assertEquals(Socks5UdpProbeMode.ASSOCIATE_ONLY, a.mode());
        assertNull(a.dnsServerAddr());

        Socks5UdpProbeConfig d = Socks5UdpProbeConfig.dnsRoundTrip(
                Duration.ofSeconds(1), "8.8.8.8:53", "dns.google", "example.com");
        assertEquals(Socks5UdpProbeMode.DNS_ROUND_TRIP, d.mode());
        assertEquals("8.8.8.8:53", d.dnsServerAddr());
        assertEquals("example.com", d.dnsQuery());
    }

    /** support falls back to FAILED for unknown values. */
    @Test
    void supportFromCodeFallback() {
        assertEquals(Socks5UdpSupport.FAILED, Socks5UdpSupport.fromCode(9999));
    }

    /** Probe a connection-refused port: either return a failure-class report, or signal the connection error via LkException. */
    @Test
    @Timeout(15)
    void probeRefusedPort() {
        NativeSupport.assumeNativeLoaded();
        Socks5UdpProbeConfig cfg = Socks5UdpProbeConfig.associateOnly(Duration.ofSeconds(2));
        try (Client client = Client.createDefault()) {
            try (Socks5UdpProbeReport report = client.socks5UdpProbe("socks5://127.0.0.1:1", cfg)) {
                assertNotNull(report.support());
                assertNotNull(report.phase());
                assertFalse(report.json().isBlank());
                assertTrue(report.proxy().contains("127.0.0.1"), () -> "proxy=" + report.proxy());
                assertTrue(EnumSet.of(Socks5UdpSupport.FAILED, Socks5UdpSupport.NOT_SOCKS5,
                                Socks5UdpSupport.UNSUPPORTED).contains(report.support()),
                        () -> "connection-refused port must not be judged usable: support=" + report.support());
            }
        } catch (LkException e) {
            assertNotNull(e.errorCode());
        }
    }

    /** Asynchronously probe a connection-refused port: the future either yields a failure-class report, or signals the connection error via an LkException wrapped in ExecutionException. */
    @Test
    @Timeout(15)
    void probeRefusedPortAsync() throws Exception {
        NativeSupport.assumeNativeLoaded();
        Socks5UdpProbeConfig cfg = Socks5UdpProbeConfig.associateOnly(Duration.ofSeconds(2));
        try (Client client = Client.createDefault()) {
            try (Socks5UdpProbeReport report =
                         client.socks5UdpProbeAsync("socks5://127.0.0.1:1", cfg).get(10, TimeUnit.SECONDS)) {
                assertNotNull(report.support());
                assertTrue(EnumSet.of(Socks5UdpSupport.FAILED, Socks5UdpSupport.NOT_SOCKS5,
                                Socks5UdpSupport.UNSUPPORTED).contains(report.support()),
                        () -> "connection-refused port must not be judged usable: support=" + report.support());
            } catch (ExecutionException e) {
                assertInstanceOf(LkException.class, e.getCause());
            }
        }
    }
}
