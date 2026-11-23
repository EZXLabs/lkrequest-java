package com.ezxlabs.lkrequest;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RequestDiagnostics} and its {@code diagnostics()} entry points. The mapping tests are pure logic; the native
 * ones run against a local server (and one networked HTTPS request for the TLS fields).
 */
class RequestDiagnosticsTest {

    /** A root identity as native writes it: a SHA-256 digest in lowercase hexadecimal. */
    private static final String ANCHOR = "e53ef88bea4c884f509d534ac60b71260cb7060d871ac63a3ca4703c218a7d82";

    /** A full document, as native produces it for an HTTPS request on a new, verified connection. */
    @Test
    void decodesFullDocument() {
        String json = "{\"cipher_suite\":\"0x1301\",\"dns_ms\":9,\"protocol\":\"h2\",\"quic_ms\":31,"
                + "\"remote_addr\":\"203.0.113.7:443\","
                + "\"schema_version\":1,\"tcp_ms\":198,\"tls_ms\":245,\"total_ms\":669,\"trust_anchor\":{"
                + "\"authenticated\":true,\"available_ids\":[\"d6790901\"],\"ech_rejected\":false,\"failure\":null,"
                + "\"matched_request\":true,\"previous_attempt\":null,\"recovered\":false,\"recovery_eligible\":false,"
                + "\"requested_ids\":[\"82df130201\",\"d6790901\"],\"verified_anchor\":\"" + ANCHOR + "\"},\"ttfb_ms\":209}";
        TrustAnchorInfo negotiation = new TrustAnchorInfo(List.of("82df130201", "d6790901"), List.of("d6790901"), true,
                Optional.of(ANCHOR), true, false, false, Optional.empty(), false, Optional.empty());
        assertEquals(new RequestDiagnostics(
                Optional.of(Duration.ofMillis(9)), Optional.of(Duration.ofMillis(198)),
                Optional.of(Duration.ofMillis(245)), Optional.of(Duration.ofMillis(31)), Optional.of(Duration.ofMillis(209)),
                Optional.of(Duration.ofMillis(669)), Optional.of("203.0.113.7:443"), Optional.of("h2"),
                Optional.of("0x1301"), Optional.of(negotiation)), RequestDiagnostics.fromJson(json));
    }

    /**
     * A recovery connection carries the failed first attempt in {@code previous_attempt}, in the shape of upstream's FFI
     * recovery test. Together with {@link #decodesFullDocument()} every boolean has its own pattern of values, so two
     * swapped fields cannot go unnoticed.
     */
    @Test
    void decodesTrustAnchorRecovery() {
        String json = "{\"total_ms\":12,\"trust_anchor\":{\"authenticated\":true,\"available_ids\":[],"
                + "\"ech_rejected\":false,\"failure\":null,\"matched_request\":false,\"previous_attempt\":{"
                + "\"authenticated\":false,\"available_ids\":[\"81fd5901\",\"d6790904\"],\"ech_rejected\":false,"
                + "\"failure\":\"certificate chain verification failed: UnknownIssuer\",\"matched_request\":false,"
                + "\"previous_attempt\":null,\"recovered\":false,\"recovery_eligible\":true,"
                + "\"requested_ids\":[\"82df130201\",\"d6790904\"],\"verified_anchor\":null},\"recovered\":true,"
                + "\"recovery_eligible\":false,\"requested_ids\":[\"81fd5901\"],\"verified_anchor\":\"" + ANCHOR + "\"}}";
        TrustAnchorInfo first = new TrustAnchorInfo(List.of("82df130201", "d6790904"), List.of("81fd5901", "d6790904"),
                false, Optional.empty(), false, false, false,
                Optional.of("certificate chain verification failed: UnknownIssuer"), true, Optional.empty());
        TrustAnchorInfo recovery = new TrustAnchorInfo(List.of("81fd5901"), List.of(), false, Optional.of(ANCHOR), true,
                false, true, Optional.empty(), false, Optional.of(first));
        assertEquals(Optional.of(recovery), RequestDiagnostics.fromJson(json).trustAnchor());
    }

    /** Phases that did not run are null in the document, and native's "nothing recorded" is {@code {}}; unknown fields are ignored. */
    @Test
    void absentFieldsMapToEmpty() {
        RequestDiagnostics none = new RequestDiagnostics(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty());
        assertEquals(none, RequestDiagnostics.fromJson("{}"));
        assertEquals(none, RequestDiagnostics.fromJson(
                "{\"dns_ms\":null,\"quic_ms\":null,\"protocol\":null,\"trust_anchor\":null,\"extra\":[1,{\"a\":2}]}"));
        assertEquals(Optional.of(Duration.ZERO),
                RequestDiagnostics.fromJson("{\"dns_ms\":0,\"tcp_ms\":null}").dns());
    }

    /** Malformed or unexpected documents are rejected (pure logic). */
    @Test
    void rejectsUnexpectedJson() {
        for (String bad : List.of("", "[]", "null", "{\"total_ms\":", "{} x", "{\"dns_ms\":\"fast\"}",
                "{\"dns_ms\":1.5}", "{\"quic_ms\":\"17\"}", "{\"protocol\":1}", "{\"remote_addr\":[\"a\"]}")) {
            assertThrows(IllegalStateException.class, () -> RequestDiagnostics.fromJson(bad), bad);
        }
        String negotiation = "{\"trust_anchor\":{\"authenticated\":true,\"available_ids\":[],\"ech_rejected\":false,"
                + "\"failure\":null,\"matched_request\":false,\"previous_attempt\":null,\"recovered\":false,"
                + "\"recovery_eligible\":false,\"requested_ids\":[],\"verified_anchor\":null}}";
        assertTrue(RequestDiagnostics.fromJson(negotiation).trustAnchor().isPresent());
        for (String bad : List.of("{\"trust_anchor\":[]}", "{\"trust_anchor\":{}}",
                negotiation.replace("\"requested_ids\":[]", "\"requested_ids\":\"82df130201\""),
                negotiation.replace("\"available_ids\":[]", "\"available_ids\":[1]"),
                negotiation.replace("\"recovered\":false", "\"recovered\":null"),
                negotiation.replace("\"previous_attempt\":null", "\"previous_attempt\":[]"))) {
            assertThrows(IllegalStateException.class, () -> RequestDiagnostics.fromJson(bad), bad);
        }
        assertThrows(NullPointerException.class, () -> new RequestDiagnostics(Optional.empty(), Optional.empty(),
                Optional.empty(), null, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty()));
        assertThrows(NullPointerException.class, () -> new TrustAnchorInfo(List.of(), null, false, Optional.empty(),
                false, false, false, Optional.empty(), false, Optional.empty()));
    }

    /** A buffered request: timings, remote address and protocol are filled in; a plain-HTTP request has no TLS. */
    @Test
    void bufferedResponseDiagnostics() throws IOException {
        NativeSupport.assumeNativeLoaded();
        HttpServer server = localServer();
        try (Client client = Client.builder().timeoutTotal(Duration.ofSeconds(5)).build();
             Session session = client.newSession();
             Response resp = session.get(url(server)).send()) {
            RequestDiagnostics diag = resp.diagnostics();
            assertEquals(Optional.of("http/1.1"), diag.protocol());
            assertTrue(diag.total().isPresent(), () -> "diag=" + diag);
            assertTrue(diag.remoteAddr().orElseThrow().endsWith(":" + server.getAddress().getPort()), () -> "diag=" + diag);
            assertEquals(Optional.empty(), diag.tls());
            assertEquals(Optional.empty(), diag.quic());
            assertEquals(Optional.empty(), diag.cipherSuite());
            assertEquals(Optional.empty(), diag.trustAnchor());
        } finally {
            server.stop(0);
        }
    }

    /** A streaming request exposes the same diagnostics once the headers have arrived. */
    @Test
    void streamingResponseDiagnostics() throws IOException {
        NativeSupport.assumeNativeLoaded();
        HttpServer server = localServer();
        try (Client client = Client.builder().timeoutTotal(Duration.ofSeconds(5)).build();
             Session session = client.newSession();
             StreamingResponse resp = session.get(url(server)).sendStreaming()) {
            assertEquals(Optional.of("http/1.1"), resp.diagnostics().protocol());
            assertEquals(Optional.empty(), resp.diagnostics().tls());
        } finally {
            server.stop(0);
        }
    }

    /** A failed request carries diagnostics on its exception. */
    @Test
    void exceptionDiagnostics() throws IOException {
        NativeSupport.assumeNativeLoaded();
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        try (Client client = Client.builder().timeoutTotal(Duration.ofSeconds(5)).build();
             Session session = client.newSession()) {
            LkException e = assertThrows(LkException.class,
                    () -> session.get("http://127.0.0.1:" + closedPort + "/").send().close());
            // The connection never came up, so nothing was negotiated
            e.diagnostics().ifPresent(diag -> {
                assertEquals(Optional.empty(), diag.protocol());
                assertEquals(Optional.empty(), diag.cipherSuite());
            });
        }
        assertEquals(Optional.empty(),
                new LkException("no diagnostics", LkErrorCode.UNKNOWN.code(), LkPhase.NONE.code(), false, -1, null)
                        .diagnostics());
    }

    /** An HTTPS request records the TLS handshake and the negotiated cipher suite. */
    @Test
    void httpsDiagnosticsIncludeTls() {
        NativeSupport.assumeNetwork();
        try (Client client = Client.createDefault();
             Session session = client.newSession();
             Response resp = session.get("https://example.com/").send()) {
            RequestDiagnostics diag = resp.diagnostics();
            assertTrue(diag.tls().isPresent(), () -> "diag=" + diag);
            assertTrue(diag.cipherSuite().isPresent(), () -> "diag=" + diag);
            assertTrue(diag.protocol().isPresent(), () -> "diag=" + diag);
            assertTrue(diag.remoteAddr().isPresent(), () -> "diag=" + diag);
        }
    }

    /** Starts a loopback HTTP server answering every request with a short body. */
    private static HttpServer localServer() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            byte[] body = "hello".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        return server;
    }

    /** The server's root URL. */
    private static String url(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    }
}
