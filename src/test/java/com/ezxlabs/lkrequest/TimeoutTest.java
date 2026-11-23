package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The read-idle timeout and disabling deadlines, against a {@link LoopbackHttpServer} that delays its headers or
 * stalls its body and a TLS server that never answers. The phase of the {@link LkErrorCode#TIMEOUT} tells which
 * deadline fired: the total one reports {@link LkPhase#NONE}. Offline; skips on libraries that predate the read-idle
 * timeout.
 */
class TimeoutTest {

    /** A deadline well below {@link LoopbackHttpServer#DELAY}. */
    private static final Duration SHORT = Duration.ofMillis(200);

    /** Skips on libraries that predate the read-idle timeout and the disable functions. */
    @BeforeEach
    void requireOptionalDeadlines() {
        NativeSupport.assumeSymbol("lk_client_builder_set_timeout_read_idle");
    }

    /**
     * A body that stops mid-way fails buffered and streaming reads once the read-idle timeout passes, the data before
     * the stall included; without it the whole body arrives.
     */
    @Test
    void readIdleTimeoutStopsAStalledBody() throws Exception {
        try (LoopbackHttpServer server = new LoopbackHttpServer()) {
            String url = server.url("/stalled-body");
            try (Client client = Client.builder().timeoutReadIdle(SHORT).build();
                 Session session = client.newSession()) {
                assertTimesOut(() -> session.get(url).send());
                try (StreamingResponse stream = session.get(url).sendStreaming()) {
                    assertEquals(200, stream.status());
                    assertEquals("ab", new String(stream.read()));
                    assertTimesOut(stream::read);
                }
            }
            assertEquals("abcd", fetch(Client.builder().timeoutReadIdle(SHORT).disableTimeoutReadIdle(), url));
        }
    }

    /** The response-header and total deadlines time out a slow answer; disabled it arrives; set again they fire again. */
    @Test
    void headerAndTotalDeadlinesCanBeDisabled() throws Exception {
        try (LoopbackHttpServer server = new LoopbackHttpServer()) {
            String url = server.url("/slow-headers");
            LkException ttfb = assertTimesOut(() -> fetch(Client.builder().timeoutTtfb(SHORT), url));
            assertNotEquals(LkPhase.NONE, ttfb.phase(), "a response-header timeout reports its phase");
            assertEquals("ok", fetch(Client.builder().timeoutTtfb(SHORT).disableTimeoutTtfb(), url));
            assertTimesOut(() -> fetch(Client.builder().disableTimeoutTtfb().timeoutTtfb(SHORT), url));

            assertEquals(LkPhase.NONE, assertTimesOut(() -> fetch(Client.builder().timeoutTotal(SHORT), url)).phase());
            assertEquals("ok", fetch(Client.builder().timeoutTotal(SHORT).disableTimeoutTotal(), url));
            assertTimesOut(() -> fetch(Client.builder().disableTimeoutTotal().timeoutTotal(SHORT), url));
        }
    }

    /** Without the TLS handshake deadline, a server that never answers the ClientHello runs into the total one. */
    @Test
    void tlsHandshakeDeadlineCanBeDisabled() throws Exception {
        try (SilentServer server = new SilentServer()) {
            LkException handshake = assertTimesOut(() -> fetch(
                    Client.builder().verify(false).timeoutTlsHandshake(SHORT), server.url()));
            assertEquals(LkPhase.TLS_HANDSHAKE, handshake.phase(), handshake::getMessage);

            LkException total = assertTimesOut(() -> fetch(Client.builder().verify(false).timeoutTlsHandshake(SHORT)
                    .disableTimeoutTlsHandshake().timeoutTotal(SHORT.multipliedBy(3)), server.url()));
            assertEquals(LkPhase.NONE, total.phase(), total::getMessage);
        }
    }

    /** With every deadline disabled a request still completes; the calls are accepted in any order. */
    @Test
    void everyDeadlineCanBeDisabled() throws Exception {
        try (LoopbackHttpServer server = new LoopbackHttpServer()) {
            ClientBuilder builder = Client.builder().timeoutReadIdle(SHORT)
                    .disableTimeoutDns().disableTimeoutTcpConnect().disableTimeoutTlsHandshake()
                    .disableTimeoutQuicConnect().disableTimeoutTtfb().disableTimeoutTotal().disableTimeoutReadIdle();
            assertEquals("ok", fetch(builder, server.url("/slow-headers")));
        }
    }

    /** Builds a client, sends one GET on a new session and returns the body. */
    private static String fetch(ClientBuilder builder, String url) {
        try (Client client = builder.build();
             Session session = client.newSession();
             Response resp = session.get(url).send()) {
            return resp.text();
        }
    }

    /** Checks that {@code call} fails with {@link LkErrorCode#TIMEOUT} and returns the exception. */
    private static LkException assertTimesOut(Executable call) {
        LkException e = assertThrows(LkException.class, call);
        assertEquals(LkErrorCode.TIMEOUT, e.errorCode(), e::getMessage);
        return e;
    }

    /** A loopback server that accepts connections and never writes to them, holding them open until it closes. */
    private static final class SilentServer implements AutoCloseable {

        private final ServerSocket socket;
        private final List<Socket> held = new CopyOnWriteArrayList<>();

        SilentServer() throws IOException {
            socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            Thread.ofVirtual().start(this::acceptLoop);
        }

        /** An HTTPS URL on the server. */
        String url() {
            return "https://127.0.0.1:" + socket.getLocalPort() + "/";
        }

        /** Accepts and holds connections until the server closes. */
        private void acceptLoop() {
            while (true) {
                try {
                    held.add(socket.accept());
                } catch (IOException closed) {
                    return;
                }
            }
        }

        @Override
        public void close() throws IOException {
            socket.close();
            for (Socket connection : held) {
                connection.close();
            }
        }
    }
}
