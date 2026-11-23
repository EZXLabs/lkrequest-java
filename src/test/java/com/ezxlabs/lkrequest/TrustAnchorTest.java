package com.ezxlabs.lkrequest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static com.ezxlabs.lkrequest.TrustAnchorAdvertisement.PROFILE;
import static com.ezxlabs.lkrequest.TrustAnchorAdvertisement.TRUSTED;
import static com.ezxlabs.lkrequest.TrustAnchorRecovery.DISABLED;
import static com.ezxlabs.lkrequest.TrustAnchorRecovery.ONCE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Trust Anchor Identifiers: {@link ClientBuilder#trustAnchorPolicy}, {@link ClientBuilder#addTrustAnchorBinding},
 * {@link LkTrustAnchor#identity} and {@link RequestDiagnostics#trustAnchor()}, against a loopback TLS 1.3 server whose
 * self-signed certificate doubles as the root. Offline; skips on libraries without Trust Anchor Identifiers.
 *
 * <p>Recovery itself needs a server that lists its trust anchors during the handshake, which JSSE cannot do; upstream
 * covers it against BoringSSL.
 */
class TrustAnchorTest {

    private static final String IDENTITY_FN = "lk_trust_anchor_identity_from_der";
    private static final String STORE_PASS = "changeit";
    /** An ID of a private deployment, as in upstream's examples: IDs are assigned to roots, not derived from them. */
    private static final String PRIVATE_ID = "81fd5901";

    private static byte[] rootDer;
    private static byte[] otherRootDer;
    private static SSLContext tls;

    /** Creates the server's root and a second, unrelated one from throwaway self-signed certificates. */
    @BeforeAll
    static void createRoots(@TempDir Path dir) throws Exception {
        if (!NativeSupport.hasSymbol(IDENTITY_FN)) {
            return; // every test skips in requireTrustAnchors()
        }
        KeyStore server = keyStore(dir.resolve("server.p12"), "CN=127.0.0.1");
        rootDer = server.getCertificate("server").getEncoded();
        otherRootDer = keyStore(dir.resolve("other.p12"), "CN=Other Test Root").getCertificate("server").getEncoded();
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(server, STORE_PASS.toCharArray());
        tls = SSLContext.getInstance("TLS");
        tls.init(keys.getKeyManagers(), null, null);
    }

    /** Skips on libraries without Trust Anchor Identifiers. */
    @BeforeEach
    void requireTrustAnchors() {
        NativeSupport.assumeSymbol(IDENTITY_FN);
    }

    /**
     * A verified connection reports the preset's IDs as sent, the identity of the root that verified it and no
     * recovery, with or without a recovery policy; a request that reuses the connection reports nothing.
     */
    @Test
    void verifiedConnectionNamesItsRoot() throws Exception {
        TrustAnchorInfo expected = new TrustAnchorInfo(profileIds("chrome_157"), List.of(), false,
                Optional.of(LkTrustAnchor.identity(rootDer)), true, false, false, Optional.empty(), false,
                Optional.empty());
        try (TlsServer server = new TlsServer()) {
            for (TrustAnchorRecovery recovery : TrustAnchorRecovery.values()) {
                try (Client client = trusting(Client.builder().preset("chrome_157"))
                        .trustAnchorPolicy(PROFILE, recovery).build();
                     Session session = client.newSession()) {
                    try (Response resp = session.get(server.url()).send()) {
                        assertEquals(Optional.of(expected), resp.diagnostics().trustAnchor(), recovery.name());
                    }
                    try (Response resp = session.get(server.url()).send()) {
                        assertEquals(Optional.empty(), resp.diagnostics().trustAnchor(), "reused connection");
                    }
                }
            }
        }
    }

    /** A handshake that fails verification reports what it requested and why it failed, without authentication. */
    @Test
    void failedHandshakeReportsWhy() throws Exception {
        try (TlsServer server = new TlsServer();
             Client client = Client.builder().preset("chrome_157").build();
             Session session = client.newSession()) {
            LkException e = assertThrows(LkException.class, () -> session.get(server.url()).send().close());
            assertEquals(LkErrorCode.TLS, e.errorCode());
            TrustAnchorInfo info = e.diagnostics().flatMap(RequestDiagnostics::trustAnchor).orElseThrow();
            assertEquals(profileIds("chrome_157"), info.requestedIds());
            assertEquals(List.of(), info.availableIds());
            assertFalse(info.authenticated());
            assertEquals(Optional.empty(), info.verifiedAnchor());
            assertTrue(info.failure().isPresent(), info::toString);
            assertFalse(info.recoveryEligible(), "the server listed no trust anchors to recover with");
        }
    }

    /**
     * {@link TrustAnchorAdvertisement#TRUSTED} replaces the preset's list with the sorted IDs of trusted roots: the
     * bundled IDs of built-in roots, which the preset lists too, and the one bound to the private root.
     */
    @Test
    void trustedAdvertisementSendsBoundIds() throws Exception {
        String identity = LkTrustAnchor.identity(rootDer);
        List<String> profile = profileIds("chrome_157");
        try (TlsServer server = new TlsServer();
             Client client = trusting(Client.builder().preset("chrome_157"))
                     .addTrustAnchorBinding(identity, PRIVATE_ID)
                     .trustAnchorPolicy(TRUSTED, DISABLED)
                     .build();
             Session session = client.newSession();
             Response resp = session.get(server.url()).send()) {
            TrustAnchorInfo info = resp.diagnostics().trustAnchor().orElseThrow();
            List<String> sent = info.requestedIds();
            assertEquals(sent.stream().sorted().distinct().toList(), sent, "sorted and distinct");
            assertTrue(sent.contains(PRIVATE_ID), sent::toString);
            List<String> bundled = sent.stream().filter(id -> !id.equals(PRIVATE_ID)).toList();
            assertFalse(bundled.isEmpty(), sent::toString);
            assertTrue(profile.containsAll(bundled), sent::toString);
            assertTrue(bundled.size() < profile.size(), "only roots are bound, not the intermediates the preset lists");
            assertEquals(Optional.of(identity), info.verifiedAnchor());
        }
    }

    /**
     * Since upstream 0.2.5 chrome_155 to chrome_157 send their trust anchor IDs in one sorted order on every
     * handshake, as Chrome does, while chrome_154 keeps shuffling them.
     */
    @Test
    void chromeSendsSortedIdsOnEveryHandshake() throws Exception {
        NativeSupport.assumeLibraryAtLeast("0.2.5");
        try (TlsServer server = new TlsServer()) {
            for (String preset : List.of("chrome_155", "chrome_156", "chrome_157")) {
                List<String> sorted = profileIds(preset).stream().sorted().toList();
                for (int i = 0; i < 3; i++) {
                    assertEquals(sorted, sentIds(server, preset), preset);
                }
            }
            List<String> first = sentIds(server, "chrome_154");
            Set<List<String>> orders = new HashSet<>(Set.of(first));
            for (int i = 0; i < 3; i++) {
                List<String> next = sentIds(server, "chrome_154");
                assertEquals(new HashSet<>(first), new HashSet<>(next));
                orders.add(next);
            }
            assertTrue(orders.size() > 1, "chrome_154 shuffles its trust anchor IDs");
        }
    }

    /** {@link ClientBuilder#build()} rejects settings it cannot honour with {@link LkErrorCode#INVALID_CONFIG}. */
    @Test
    void buildRejectsSettingsItCannotHonour() {
        String identity = LkTrustAnchor.identity(rootDer);
        Map<String, Consumer<ClientBuilder>> cases = new LinkedHashMap<>();
        cases.put("recovery without verification", b -> b.verify(false).trustAnchorPolicy(PROFILE, ONCE));
        cases.put("recovery with proxy-to-direct fallback",
                b -> b.fallbackProxyToDirect(true).trustAnchorPolicy(PROFILE, ONCE));
        cases.put("preset without a trust_anchors slot", b -> b.preset("firefox_147").trustAnchorPolicy(TRUSTED, DISABLED));
        cases.put("root the client does not trust", b -> b.addTrustAnchorBinding(identity, PRIVATE_ID));
        cases.put("one ID bound to two roots", b -> trusting(b).addCaCertPem(pem(otherRootDer))
                .addTrustAnchorBinding(identity, PRIVATE_ID)
                .addTrustAnchorBinding(LkTrustAnchor.identity(otherRootDer), PRIVATE_ID));
        // Reaches build only if the JSON for native escapes the quotes and the backslash
        cases.put("identity that needs escaping", b -> b.addTrustAnchorBinding("\"quoted\" \\ name", PRIVATE_ID));
        if (tlsSynthesisSupported()) {
            cases.put("TLS synthesis", b -> b.randomize(RandomizeMode.RECOMBINE, 0).trustAnchorPolicy(TRUSTED, DISABLED));
        }
        cases.forEach((name, settings) -> {
            try (ClientBuilder builder = Client.builder()) {
                settings.accept(builder);
                LkException e = assertThrows(LkException.class, builder::build, name);
                assertEquals(LkErrorCode.INVALID_CONFIG, e.errorCode(), name);
            }
        });
    }

    /**
     * Settings a client can honour build: recovery on the bundled IDs alone, the trusted advertisement with
     * extension-order randomization, a repeated binding, and the default policy spelled out on a preset without a
     * {@code trust_anchors} slot.
     */
    @Test
    void buildAcceptsSettingsItCanHonour() {
        String identity = LkTrustAnchor.identity(rootDer);
        List<Consumer<ClientBuilder>> cases = List.of(
                b -> b.trustAnchorPolicy(PROFILE, ONCE),
                b -> b.trustAnchorPolicy(TRUSTED, ONCE),
                b -> b.randomize(RandomizeMode.EXTENSION_ORDER, 0).trustAnchorPolicy(TRUSTED, DISABLED),
                b -> trusting(b).addTrustAnchorBinding(identity, PRIVATE_ID).addTrustAnchorBinding(identity, PRIVATE_ID),
                b -> b.preset("firefox_147").trustAnchorPolicy(PROFILE, DISABLED));
        for (Consumer<ClientBuilder> settings : cases) {
            ClientBuilder builder = Client.builder();
            settings.accept(builder);
            try (Client client = builder.build()) {
                assertNotNull(client);
            }
        }
    }

    /** A malformed ID is rejected when it is added: an ID is 1 to 32 bytes of minimal RELATIVE-OID, in hexadecimal. */
    @Test
    void addTrustAnchorBindingRejectsMalformedIds() {
        String identity = LkTrustAnchor.identity(rootDer);
        for (String id : List.of("", "8", "zz", "80", "81", "01".repeat(33))) {
            try (ClientBuilder builder = Client.builder()) {
                assertThrows(LkException.class, () -> builder.addTrustAnchorBinding(identity, id), id);
            }
        }
    }

    /** An identity is 64 lowercase hexadecimal characters, differs between roots, and needs a certificate. */
    @Test
    void identityNamesRootCertificates() {
        String identity = LkTrustAnchor.identity(rootDer);
        assertTrue(identity.matches("[0-9a-f]{64}"), identity);
        assertEquals(identity, LkTrustAnchor.identity(rootDer.clone()));
        assertNotEquals(identity, LkTrustAnchor.identity(otherRootDer));
        assertThrows(LkException.class,
                () -> LkTrustAnchor.identity("not a certificate".getBytes(StandardCharsets.US_ASCII)));
        assertThrows(LkException.class, () -> LkTrustAnchor.identity(new byte[0]));
    }

    /** Adds the server's root to {@code builder}'s trusted certificates. */
    private static ClientBuilder trusting(ClientBuilder builder) {
        return builder.addCaCertPem(pem(rootDer));
    }

    /** The trust anchor IDs one fresh handshake of {@code preset} sends, as its diagnostics report them. */
    private static List<String> sentIds(TlsServer server, String preset) {
        try (Client client = Client.builder().preset(preset).verify(false).build();
             Session session = client.newSession();
             Response resp = session.get(server.url()).send()) {
            return resp.diagnostics().trustAnchor().orElseThrow().requestedIds();
        }
    }

    /** The trust anchor IDs preset {@code name}'s TLS profile lists, in its order. */
    private static List<String> profileIds(String name) throws JsonProcessingException {
        JsonNode preset = new ObjectMapper().readTree(LkPreset.detailJson(name));
        for (JsonNode extension : preset.path("tls_profile").path("extensions")) {
            JsonNode source = extension.path("source");
            if (source.path("type").asText().equals("trust_anchor_ids")) {
                List<String> ids = new ArrayList<>();
                source.path("ids").forEach(id -> ids.add(id.asText()));
                return ids;
            }
        }
        throw new AssertionError(name + " has no trust_anchors extension");
    }

    /** Whether the library can synthesize TLS fingerprints, which needs its {@code synthetic-fp} feature. */
    private static boolean tlsSynthesisSupported() {
        try (ClientBuilder builder = Client.builder()) {
            builder.randomize(RandomizeMode.RECOMBINE, 0).build().close();
            return true;
        } catch (LkException e) {
            return false;
        }
    }

    /** {@code der} as a PEM certificate. */
    private static byte[] pem(byte[] der) {
        String base64 = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der);
        return ("-----BEGIN CERTIFICATE-----\n" + base64 + "\n-----END CERTIFICATE-----\n")
                .getBytes(StandardCharsets.US_ASCII);
    }

    /** Creates a key store holding one throwaway self-signed certificate valid for 127.0.0.1, so no key is committed. */
    private static KeyStore keyStore(Path file, String subject) throws Exception {
        Process keytool = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", subject, "-ext", "SAN=IP:127.0.0.1", "-validity", "2",
                "-storetype", "PKCS12", "-keystore", file.toString(), "-storepass", STORE_PASS)
                .redirectErrorStream(true)
                .start();
        String output = new String(keytool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, keytool.waitFor(), () -> "keytool failed: " + output);
        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(file)) {
            store.load(in, STORE_PASS.toCharArray());
        }
        return store;
    }

    /** A loopback TLS 1.3 server presenting the root's certificate and answering every HTTP/1.1 request with 200. */
    private static final class TlsServer implements AutoCloseable {

        private final SSLServerSocket socket;

        TlsServer() throws IOException {
            socket = (SSLServerSocket) tls.getServerSocketFactory()
                    .createServerSocket(0, 50, InetAddress.getLoopbackAddress());
            socket.setEnabledProtocols(new String[]{"TLSv1.3"});
            Thread.ofVirtual().start(this::acceptLoop);
        }

        /** The server's root URL. */
        String url() {
            return "https://127.0.0.1:" + socket.getLocalPort() + "/";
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

        /** Answers the bodiless requests of one keep-alive connection until the client closes it. */
        private void serve(Socket connection) {
            try (connection) {
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(connection.getInputStream(), StandardCharsets.ISO_8859_1));
                OutputStream out = connection.getOutputStream();
                while (in.readLine() != null) { // the request line
                    skipHeaders(in);
                    out.write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                }
            } catch (IOException disconnected) {
                // The client closed the connection, or rejected the certificate during the handshake
            }
        }

        /** Reads up to and including the blank line that ends a request's headers. */
        private static void skipHeaders(BufferedReader in) throws IOException {
            String line;
            do {
                line = in.readLine();
            } while (line != null && !line.isEmpty());
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
