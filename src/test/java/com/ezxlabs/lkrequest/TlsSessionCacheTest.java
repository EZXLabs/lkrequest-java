package com.ezxlabs.lkrequest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link ClientBuilder#tlsSessionCache}, {@link ClientBuilder#tlsSessionCacheTtl} and
 * {@link ClientBuilder#resetTlsSessionCacheTtl}: what the fingerprint reports, and whether a second connection to a
 * loopback TLS 1.3 server offers to resume the first one's session, read from the {@code pre_shared_key} extension of
 * its ClientHello. Offline; skips on libraries that predate cache control.
 */
class TlsSessionCacheTest {

    private static final String STORE_PASS = "changeit";
    /** The TLS {@code pre_shared_key} extension, which a ClientHello carries only when it resumes a session. */
    private static final int PRE_SHARED_KEY = 41;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static SSLContext tls;

    /** Creates the server's throwaway self-signed certificate. */
    @BeforeAll
    static void createServerKey(@TempDir Path dir) throws Exception {
        if (!NativeSupport.hasSymbol("lk_client_builder_set_tls_session_cache_enabled")) {
            return; // every test skips in requireCacheControl()
        }
        Path file = dir.resolve("server.p12");
        Process keytool = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=127.0.0.1", "-ext", "SAN=IP:127.0.0.1", "-validity", "2",
                "-storetype", "PKCS12", "-keystore", file.toString(), "-storepass", STORE_PASS)
                .redirectErrorStream(true)
                .start();
        String output = new String(keytool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, keytool.waitFor(), () -> "keytool failed: " + output);
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(file)) {
            store.load(in, STORE_PASS.toCharArray());
        }
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(store, STORE_PASS.toCharArray());
        tls = SSLContext.getInstance("TLSv1.3");
        tls.init(keys.getKeyManagers(), null, null);
    }

    /** Skips on libraries without cache control. */
    @BeforeEach
    void requireCacheControl() {
        NativeSupport.assumeSymbol("lk_client_builder_set_tls_session_cache_enabled");
    }

    /**
     * The fingerprint reports whether sessions are actually cached, which a zero lifetime rules out too, and the
     * lifetime, {@code null} meaning the version-specific defaults.
     */
    @Test
    void fingerprintReportsThePolicy() throws Exception {
        assertEquals(policy(true, null), policy(Client.builder()));
        assertEquals(policy(true, null), policy(Client.builder().tlsSessionCache(false).tlsSessionCache(true)));
        assertEquals(policy(true, 300_000L), policy(Client.builder().tlsSessionCacheTtl(Duration.ofMinutes(5))));
        assertEquals(policy(false, 300_000L),
                policy(Client.builder().tlsSessionCache(false).tlsSessionCacheTtl(Duration.ofMinutes(5))));
        assertEquals(policy(false, 0L), policy(Client.builder().tlsSessionCacheTtl(Duration.ZERO)));
        assertEquals(policy(true, null),
                policy(Client.builder().tlsSessionCacheTtl(Duration.ZERO).resetTlsSessionCacheTtl()));
        assertEquals(policy(false, null),
                policy(Client.builder().tlsSessionCache(false).tlsSessionCacheTtl(Duration.ZERO).resetTlsSessionCacheTtl()));
    }

    /**
     * By default the second connection resumes the first one's session; disabling the cache or a zero lifetime stops
     * that, and resetting the lifetime restores it unless the cache is disabled.
     */
    @Test
    void cacheDecidesWhetherConnectionsResume() throws Exception {
        assertEquals(List.of(false, true), offeredResumption(Client.builder()));
        assertEquals(List.of(false, false), offeredResumption(Client.builder().tlsSessionCache(false)));
        assertEquals(List.of(false, false), offeredResumption(Client.builder().tlsSessionCacheTtl(Duration.ZERO)));
        assertEquals(List.of(false, true),
                offeredResumption(Client.builder().tlsSessionCacheTtl(Duration.ZERO).resetTlsSessionCacheTtl()));
        assertEquals(List.of(false, false),
                offeredResumption(Client.builder().tlsSessionCache(false).resetTlsSessionCacheTtl()));
    }

    /** Sends two requests on separate connections and reports, per connection, whether its ClientHello resumed. */
    private static List<Boolean> offeredResumption(ClientBuilder builder) throws Exception {
        try (ResumptionServer server = new ResumptionServer();
             Client client = builder.verify(false).build();
             Session session = client.newSession()) {
            for (int i = 0; i < 2; i++) {
                try (Response resp = session.get(server.url()).send()) {
                    assertEquals(200, resp.status());
                }
                session.clearConnectionPool();
            }
            return server.offered();
        }
    }

    /** The {@code tls_session_cache} policy of the fingerprint of a client built from {@code builder}. */
    private static JsonNode policy(ClientBuilder builder) throws Exception {
        try (Client client = builder.build()) {
            return MAPPER.readTree(client.fingerprintInfoJson()).get("tls_session_cache");
        }
    }

    /**
     * The policy object the fingerprint reports for {@code enabled} and {@code ttlMs} ({@code null} for defaults),
     * parsed like the fingerprint so that numbers compare equal.
     */
    private static JsonNode policy(boolean enabled, Long ttlMs) throws Exception {
        return MAPPER.readTree("{\"enabled\":" + enabled + ",\"ttl_ms\":" + ttlMs + "}");
    }

    /**
     * A loopback TLS 1.3 server that reads each connection's ClientHello itself, notes whether it offers a session to
     * resume, then lets JSSE complete the handshake from the bytes it read and answers one request with 200 before
     * closing the connection. JSSE issues a session ticket on every handshake.
     */
    private static final class ResumptionServer implements AutoCloseable {

        private final ServerSocket socket;
        private final List<Boolean> offered = new CopyOnWriteArrayList<>();

        ResumptionServer() throws IOException {
            socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            Thread.ofVirtual().start(this::acceptLoop);
        }

        /** The server's root URL. */
        String url() {
            return "https://127.0.0.1:" + socket.getLocalPort() + "/";
        }

        /** Whether each connection's ClientHello offered a session to resume, in the order they arrived. */
        List<Boolean> offered() {
            return List.copyOf(offered);
        }

        /** Serves each connection on its own virtual thread until the server closes. */
        private void acceptLoop() {
            while (true) {
                try {
                    Socket connection = socket.accept();
                    Thread.ofVirtual().start(() -> serve(connection));
                } catch (IOException closed) {
                    return;
                }
            }
        }

        /** Records the ClientHello, completes the handshake and answers one request. */
        private void serve(Socket connection) {
            try (connection) {
                byte[] record = readRecord(new DataInputStream(connection.getInputStream()));
                offered.add(hasExtension(record, PRE_SHARED_KEY));
                try (SSLSocket session = (SSLSocket) tls.getSocketFactory()
                        .createSocket(connection, new ByteArrayInputStream(record), true)) {
                    session.setUseClientMode(false);
                    BufferedReader in = new BufferedReader(
                            new InputStreamReader(session.getInputStream(), StandardCharsets.ISO_8859_1));
                    for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
                        // Skip the request line and headers
                    }
                    OutputStream out = session.getOutputStream();
                    out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
                            .getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                }
            } catch (IOException disconnected) {
                // The client went away
            }
        }

        /** Reads one whole TLS record, header included; a ClientHello fits in one. */
        private static byte[] readRecord(DataInputStream in) throws IOException {
            byte[] record = new byte[5];
            in.readFully(record);
            int length = ((record[3] & 0xFF) << 8) | (record[4] & 0xFF);
            byte[] whole = new byte[5 + length];
            System.arraycopy(record, 0, whole, 0, 5);
            in.readFully(whole, 5, length);
            return whole;
        }

        /** Whether the ClientHello in {@code record} carries extension {@code type}. */
        private static boolean hasExtension(byte[] record, int type) {
            int p = 5 + 4 + 2 + 32;                 // record header, handshake header, legacy_version, random
            p += 1 + (record[p] & 0xFF);            // legacy_session_id
            p += 2 + u16(record, p);                // cipher_suites
            p += 1 + (record[p] & 0xFF);            // legacy_compression_methods
            int end = p + 2 + u16(record, p);
            for (p += 2; p + 4 <= end; p += 4 + u16(record, p + 2)) {
                if (u16(record, p) == type) {
                    return true;
                }
            }
            return false;
        }

        /** The big-endian 16-bit value at {@code offset}. */
        private static int u16(byte[] bytes, int offset) {
            return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
