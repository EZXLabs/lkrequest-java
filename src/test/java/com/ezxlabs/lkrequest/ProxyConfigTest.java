package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link ProxyConfig} tests; all offline, the wire check runs against a local CONNECT stub. */
class ProxyConfigTest {

    /** The URL rendering tracks credential changes; header credentials have no URL form. */
    @Test
    void urlReflectsCredentials() {
        NativeSupport.assumeNativeLoaded();
        try (ProxyConfig config = ProxyConfig.parse("http://al:s3cret@proxy.example:8080")) {
            assertEquals("http://al:s3cret@proxy.example:8080", config.url());

            config.userPass("bob", "pw2");
            assertEquals("http://bob:pw2@proxy.example:8080", config.url());

            config.httpAuth("Preshared", "psk-value");
            assertEquals("http://proxy.example:8080", config.url());
        }
    }

    /** Identities differ per credential and never leak a password or encoded credential. */
    @Test
    void identityDistinguishesCredentialsWithoutSecrets() {
        NativeSupport.assumeNativeLoaded();
        try (ProxyConfig anonymous = ProxyConfig.parse("http://proxy.example:8080");
             ProxyConfig alice = ProxyConfig.parse("http://al:s3cret@proxy.example:8080");
             ProxyConfig psk = ProxyConfig.parse("http://proxy.example:8080").httpAuth("Preshared", "psk-value")) {
            Set<String> ids = Set.of(anonymous.identity(), alice.identity(), psk.identity());
            assertEquals(3, ids.size(), () -> "identities should be pairwise distinct: " + ids);
            assertFalse(alice.identity().contains("s3cret"), alice.identity());
            assertFalse(psk.identity().contains("psk-value"), psk.identity());
        }
    }

    /** SOCKS5 has no header to carry an HTTP credential, so setting one is rejected. */
    @Test
    void socks5RejectsHeaderCredentials() {
        NativeSupport.assumeNativeLoaded();
        try (ProxyConfig config = ProxyConfig.parse("socks5h://u:p@proxy.example:1080")) {
            assertThrows(LkException.class, () -> config.httpAuth("Bearer", "token"));
            assertEquals("socks5h://u:p@proxy.example:1080", config.url(), "a rejected setter leaves the config intact");
        }
    }

    /** Malformed URLs and unsupported schemes are rejected at parse time. */
    @Test
    void invalidUrlsRejected() {
        NativeSupport.assumeNativeLoaded();
        assertThrows(LkException.class, () -> ProxyConfig.parse("not a url"));
        assertThrows(LkException.class, () -> ProxyConfig.parse("ftp://proxy.example:21"));
    }

    /** A closed config can no longer be handed to a builder. */
    @Test
    void closedConfigRejectedByConsumers() {
        NativeSupport.assumeNativeLoaded();
        ProxyConfig config = ProxyConfig.parse("http://proxy.example:8080");
        config.close();
        try (Client client = Client.createDefault();
             SessionBuilder builder = new SessionBuilder(client);
             ProxyPoolBuilder poolBuilder = new ProxyPoolBuilder()) {
            assertThrows(IllegalStateException.class, () -> builder.proxy(config));
            assertThrows(IllegalStateException.class, () -> poolBuilder.addProxy(config));
        }
    }

    /** Consumers copy the config: closing it before build() does not affect the built session. */
    @Test
    void sessionBuildsAfterConfigClosed() {
        NativeSupport.assumeNativeLoaded();
        try (Client client = Client.createDefault()) {
            SessionBuilder builder = new SessionBuilder(client);
            try (ProxyConfig config = ProxyConfig.parse("http://al:s3cret@proxy.example:8080")) {
                builder.proxy(config);
            }
            try (Session session = builder.build()) {
                assertTrue(session.connectionPoolStats().total() >= 0);
            }
        }
    }

    /** The chosen auth header, and only that one, carries the credential on the wire. */
    @Test
    void authHeaderSelectsWireHeader() throws Exception {
        NativeSupport.assumeNativeLoaded();
        for (ProxyAuthHeader header : ProxyAuthHeader.values()) {
            String request = captureConnect(header);
            String expected = header == ProxyAuthHeader.AUTHORIZATION ? "Authorization" : "Proxy-Authorization";
            String other = header == ProxyAuthHeader.AUTHORIZATION ? "Proxy-Authorization" : "Authorization";
            assertTrue(request.startsWith("CONNECT target.example:443 "), request);
            assertTrue(request.contains("\r\n" + expected + ": Preshared psk-value\r\n"), request);
            assertFalse(request.contains("\r\n" + other + ":"), request);
        }
    }

    /** {@code markBad} takes the identity: marking by identity takes the proxy out of rotation, marking by URL does not. */
    @Test
    void markBadByIdentityTakesEffect() throws Exception {
        NativeSupport.assumeNativeLoaded();
        String first = "http://127.0.0.1:18081";
        String second = "http://127.0.0.1:18082";
        try (ProxyConfig firstConfig = ProxyConfig.parse(first);
             ProxyConfig secondConfig = ProxyConfig.parse(second);
             ProxyPool pool = new ProxyPoolBuilder()
                     .addProxy(first)
                     .addProxy(secondConfig)
                     .rotation(RotationStrategy.ROUND_ROBIN)
                     .badProxyConfig(1, Duration.ofSeconds(60), Duration.ofSeconds(60), 1)
                     .build()) {
            assertTrue(sampleUrls(pool).contains(first));

            pool.markBad(first);
            Thread.sleep(200);
            assertTrue(sampleUrls(pool).contains(first), "a URL is not an identity; marking it must be a no-op");

            pool.markBad(firstConfig.identity());
            // The mark is recorded on a background task, so poll for it
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            Set<String> urls = sampleUrls(pool);
            while (urls.contains(first) && System.nanoTime() < deadline) {
                Thread.sleep(20);
                urls = sampleUrls(pool);
            }
            assertEquals(Set.of(second), urls);
        }
    }

    /** Acquires a few proxies in a row and returns the set of URLs handed out. */
    private static Set<String> sampleUrls(ProxyPool pool) {
        Set<String> urls = new HashSet<>();
        for (int i = 0; i < 6; i++) {
            try (ProxyGuard guard = pool.acquire()) {
                urls.add(guard.url());
            }
        }
        return urls;
    }

    /** Sends one HTTPS request through a local CONNECT stub with a Preshared credential and returns the request head it saw. */
    private static String captureConnect(ProxyAuthHeader header) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CompletableFuture<String> seen = CompletableFuture.supplyAsync(() -> acceptOnce(server));
            try (ProxyConfig config = ProxyConfig.parse("http://127.0.0.1:" + server.getLocalPort())
                    .httpAuth("Preshared", "psk-value")
                    .authHeader(header);
                 Client client = Client.builder().timeoutTotal(Duration.ofSeconds(5)).build();
                 Session session = new SessionBuilder(client).proxy(config).build()) {
                // The stub refuses the tunnel, so the request itself is expected to fail
                assertThrows(LkException.class, () -> session.get("https://target.example/").send().close());
            }
            return seen.get(5, TimeUnit.SECONDS);
        }
    }

    /** Accepts one connection, reads its request head, and refuses the tunnel with 502. */
    private static String acceptOnce(ServerSocket server) {
        try (Socket socket = server.accept()) {
            InputStream in = socket.getInputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int b;
            while ((b = in.read()) != -1) {
                head.write(b);
                if (head.toString(StandardCharsets.ISO_8859_1).endsWith("\r\n\r\n")) {
                    break;
                }
            }
            socket.getOutputStream().write(
                    "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
            return head.toString(StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            throw new IllegalStateException("CONNECT stub failed", e);
        }
    }
}
