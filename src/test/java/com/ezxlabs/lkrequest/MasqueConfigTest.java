package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link MasqueConfig} tests. The bundled libraries lack the {@code masque} feature, so by default only the
 * "unavailable" path runs; the rest need {@code -Dlkrequest.library.path=} pointing at a library built with it.
 */
class MasqueConfigTest {

    /** A self-signed CA certificate (no private key), used only as a trust-anchor input. */
    private static final String CA_PEM = """
            -----BEGIN CERTIFICATE-----
            MIIBjjCCATWgAwIBAgIUA3iB+OWFJXnrSrIJl09F9S+FikkwCgYIKoZIzj0EAwIw
            HDEaMBgGA1UEAwwRbWFzcXVlLWNhLmV4YW1wbGUwIBcNMjYwOTI1MTMyNTA2WhgP
            MjEyNjA5MDExMzI1MDZaMBwxGjAYBgNVBAMMEW1hc3F1ZS1jYS5leGFtcGxlMFkw
            EwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEu91G5nxaJlO9PIicY2Pcyko08lqn99KG
            Xgeb3g2pYKazvPr7iv4KrmqUipEfX5VvQsHKbsYcuD6qo3bADtvU26NTMFEwHQYD
            VR0OBBYEFJjCZsCCs5yAe8bLD9g8aR4Lx7YnMB8GA1UdIwQYMBaAFJjCZsCCs5yA
            e8bLD9g8aR4Lx7YnMA8GA1UdEwEB/wQFMAMBAf8wCgYIKoZIzj0EAwIDRwAwRAIg
            eAtqXMTmbt4hfGyaHKrbEBz5TBQHbuOqD0MDYY3VV38CIFoMCCKP6TRu1XFDnupp
            dAUecvjAZWI9t9IpLk9H9Muj
            -----END CERTIFICATE-----
            """;

    /** Whether the loaded library has the {@code masque} feature; constructing a config is the only probe. */
    private static boolean masqueAvailable() {
        try (MasqueConfig ignored = new MasqueConfig()) {
            return true;
        } catch (LkException e) {
            return false;
        }
    }

    /** Without the feature, construction fails naming it, and {@code masque://} URLs are rejected. */
    @Test
    void unavailableWithoutMasqueFeature() {
        NativeSupport.assumeNativeLoaded();
        Assumptions.assumeFalse(masqueAvailable(), "library has the masque feature");
        LkException e = assertThrows(LkException.class, MasqueConfig::new);
        assertTrue(e.getMessage().contains("masque"), e.getMessage());
        assertThrows(LkException.class, () -> ProxyConfig.parse("masque://proxy.example"));
        assertFalse(LkRequest.featureSupported("masque"));
    }

    /** All three consumers reject a null config before reaching native. */
    @Test
    void consumersRejectNull() {
        NativeSupport.assumeNativeLoaded();
        try (Client client = Client.createDefault();
             ClientBuilder clientBuilder = Client.builder();
             ProxyPoolBuilder proxyPool = new ProxyPoolBuilder();
             SessionPoolBuilder sessionPool = new SessionPoolBuilder(client)) {
            assertThrows(NullPointerException.class, () -> clientBuilder.masque(null));
            assertThrows(NullPointerException.class, () -> proxyPool.masqueTunnelProbe(null));
            assertThrows(NullPointerException.class, () -> sessionPool.masqueTunnelProbe(null));
        }
    }

    /** Every setter chains and the config feeds all three consumers; {@code masque://} parses with port 443. */
    @Test
    void settersAndConsumersOnMasqueLibrary() {
        NativeSupport.assumeNativeLoaded();
        Assumptions.assumeTrue(masqueAvailable(), "library lacks the masque feature");
        try (MasqueConfig config = new MasqueConfig()
                .addCaCertsPem(CA_PEM.getBytes(StandardCharsets.US_ASCII))
                .addCaCertDer(new byte[]{0x30, 0x00})
                .useNativeCerts(false)
                .serverName("proxy.example")
                .serverName(null)
                .tunnelIdleTimeout(Duration.ZERO)
                .maxIdleTunnels(0)
                .verify(true);
             ProxyConfig proxy = ProxyConfig.parse("masque://proxy.example");
             Client client = Client.builder().masque(config).build();
             Session session = new SessionBuilder(client).proxy(proxy).build()) {
            assertEquals("masque://proxy.example:443", proxy.url());
            assertTrue(session.connectionPoolStats().total() >= 0);
        }
    }

    /** Bad trust-anchor input and a blank server name are rejected up front. */
    @Test
    void invalidInputsRejectedOnMasqueLibrary() {
        NativeSupport.assumeNativeLoaded();
        Assumptions.assumeTrue(masqueAvailable(), "library lacks the masque feature");
        try (MasqueConfig config = new MasqueConfig()) {
            assertThrows(LkException.class, () -> config.addCaCertsPem("not pem".getBytes(StandardCharsets.US_ASCII)));
            byte[] noCertificate = "-----BEGIN FOO-----\nAAAA\n-----END FOO-----\n".getBytes(StandardCharsets.US_ASCII);
            assertThrows(LkException.class, () -> config.addCaCertsPem(noCertificate));
            assertThrows(LkException.class, () -> config.serverName("   "));
        }
    }

    /** The tunnel probe requires a health check, which may be configured before or after it. */
    @Test
    void tunnelProbeRequiresHealthCheck() {
        NativeSupport.assumeNativeLoaded();
        Assumptions.assumeTrue(masqueAvailable(), "library lacks the masque feature");
        Duration interval = Duration.ofSeconds(60);
        Duration timeout = Duration.ofSeconds(5);
        try (MasqueConfig config = new MasqueConfig(); Client client = Client.createDefault()) {
            assertThrows(LkException.class,
                    () -> new ProxyPoolBuilder().addProxy("masque://127.0.0.1:1").masqueTunnelProbe(config).build());
            assertThrows(LkException.class,
                    () -> new SessionPoolBuilder(client).masqueTunnelProbe(config).build());

            try (ProxyPool probeFirst = new ProxyPoolBuilder().addProxy("masque://127.0.0.1:1")
                    .masqueTunnelProbe(config).healthCheck("127.0.0.1", 9, interval, timeout).build();
                 ProxyPool checkFirst = new ProxyPoolBuilder().addProxy("masque://127.0.0.1:1")
                         .healthCheck("127.0.0.1", 9, interval, timeout).masqueTunnelProbe(config).build();
                 SessionPool sessionProbeFirst = new SessionPoolBuilder(client)
                         .masqueTunnelProbe(config).healthCheck("127.0.0.1", 9, interval, timeout).build();
                 SessionPool sessionCheckFirst = new SessionPoolBuilder(client)
                         .healthCheck("127.0.0.1", 9, interval, timeout).masqueTunnelProbe(config).build()) {
                assertTrue(probeFirst.maxConcurrent() > 0);
                assertTrue(checkFirst.maxConcurrent() > 0);
            }
        }
    }
}
