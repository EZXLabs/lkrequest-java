package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLServerSocket;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@link Request#h2PriorityWeight}, ported from upstream's FFI and H2 wire tests: a loopback TLS server negotiates h2
 * and records the weight in each request's HEADERS frame. Offline; skips on libraries that predate the setter.
 */
class H2PriorityWeightTest {

    private static final String SETTER = "lk_request_set_h2_priority_weight";
    private static final String STORE_PASS = "changeit";

    private static SSLContext tls;

    /** Builds the server's TLS context from a throwaway self-signed certificate, so no key is committed. */
    @BeforeAll
    static void createTlsContext(@TempDir Path dir) throws Exception {
        if (!NativeSupport.hasSymbol(SETTER)) {
            return; // every test skips in requireSetter()
        }
        Path keystore = dir.resolve("server.p12");
        Process keytool = new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=127.0.0.1", "-ext", "SAN=IP:127.0.0.1", "-validity", "2",
                "-storetype", "PKCS12", "-keystore", keystore.toString(), "-storepass", STORE_PASS)
                .redirectErrorStream(true)
                .start();
        String output = new String(keytool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, keytool.waitFor(), () -> "keytool failed: " + output);

        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(keystore)) {
            store.load(in, STORE_PASS.toCharArray());
        }
        KeyManagerFactory keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        keys.init(store, STORE_PASS.toCharArray());
        tls = SSLContext.getInstance("TLS");
        tls.init(keys.getKeyManagers(), null, null);
    }

    /** Skips on libraries that predate the setter. */
    @BeforeEach
    void requireSetter() {
        NativeSupport.assumeSymbol(SETTER);
    }

    /** An explicit weight is sent on the first request of a fresh connection, buffered or streaming. */
    @Test
    void firstRequestCarriesWeight() throws Exception {
        try (H2Server server = new H2Server()) {
            for (int weight : new int[]{0, 21, 255}) {
                try (Client client = newClient();
                     Session session = client.newSession();
                     Response resp = session.get(server.url()).h2PriorityWeight(weight).send()) {
                    assertEquals(200, resp.status());
                    assertEquals(HttpVersion.HTTP_2, resp.version());
                }
                assertEquals(weight, server.nextWeight());
            }
            try (Client client = newClient();
                 Session session = client.newSession();
                 StreamingResponse resp = session.get(server.url()).h2PriorityWeight(21).sendStreaming()) {
                assertEquals(200, resp.status());
            }
            assertEquals(21, server.nextWeight());
        }
    }

    /** The weight applies to its own request only: the next request goes back to the profile's weight. */
    @Test
    void weightAppliesToOneRequest() throws Exception {
        try (H2Server server = new H2Server();
             Client client = newClient();
             Session session = client.newSession()) {
            send(session.get(server.url()));
            int profileWeight = server.nextWeight();
            int override = profileWeight == 21 ? 22 : 21;

            send(session.get(server.url()).h2PriorityWeight(override));
            assertEquals(override, server.nextWeight());
            send(session.get(server.url()));
            assertEquals(profileWeight, server.nextWeight());
            assertNotEquals(-1, profileWeight, "the default profile sends legacy HEADERS priority");
        }
    }

    /** Weights outside 0-255 are rejected without touching the request, and a sent request cannot be changed. */
    @Test
    void rejectsInvalidUse() throws Exception {
        try (H2Server server = new H2Server();
             Client client = newClient();
             Session session = client.newSession();
             Request request = session.get(server.url())) {
            assertThrows(IllegalArgumentException.class, () -> request.h2PriorityWeight(-1));
            assertThrows(IllegalArgumentException.class, () -> request.h2PriorityWeight(256));
            send(request.h2PriorityWeight(255).h2PriorityWeight(7));
            assertEquals(7, server.nextWeight());
            assertThrows(IllegalStateException.class, () -> request.h2PriorityWeight(21));
        }
    }

    /** A client that accepts the throwaway certificate. */
    private static Client newClient() {
        return Client.builder().verify(false).timeoutTotal(Duration.ofSeconds(5)).build();
    }

    /** Sends a request and checks that it succeeded. */
    private static void send(Request request) {
        try (Response resp = request.send()) {
            assertEquals(200, resp.status());
        }
    }

    /** A loopback TLS server speaking just enough HTTP/2 to answer requests and record their HEADERS weights. */
    private static final class H2Server implements AutoCloseable {

        private static final int TYPE_HEADERS = 0x1;
        private static final int TYPE_SETTINGS = 0x4;
        private static final int FLAG_ACK = 0x1;
        private static final int FLAG_END_STREAM = 0x1;
        private static final int FLAG_END_HEADERS = 0x4;
        private static final int FLAG_PADDED = 0x8;
        private static final int FLAG_PRIORITY = 0x20;

        private final SSLServerSocket socket;
        private final BlockingQueue<Integer> weights = new LinkedBlockingQueue<>();

        H2Server() throws IOException {
            socket = (SSLServerSocket) tls.getServerSocketFactory()
                    .createServerSocket(0, 50, InetAddress.getLoopbackAddress());
            SSLParameters params = socket.getSSLParameters();
            params.setApplicationProtocols(new String[]{"h2"});
            socket.setSSLParameters(params);
            Thread.ofVirtual().start(this::acceptLoop);
        }

        /** The server's root URL. */
        String url() {
            return "https://127.0.0.1:" + socket.getLocalPort() + "/";
        }

        /** The weight of the next HEADERS frame received, or -1 if it carried no priority. */
        int nextWeight() throws InterruptedException {
            Integer weight = weights.poll(5, TimeUnit.SECONDS);
            assertNotNull(weight, "no HEADERS frame received");
            return weight;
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

        /** Acknowledges the client's SETTINGS and answers every HEADERS frame with an empty 200. */
        private void serve(Socket connection) {
            try (connection) {
                DataInputStream in = new DataInputStream(connection.getInputStream());
                OutputStream out = connection.getOutputStream();
                in.readFully(new byte[24]); // client connection preface
                out.write(frame(TYPE_SETTINGS, 0, 0, new byte[0]));
                out.flush();
                while (true) {
                    int length = in.readUnsignedByte() << 16 | in.readUnsignedShort();
                    int type = in.readUnsignedByte();
                    int flags = in.readUnsignedByte();
                    int stream = in.readInt() & 0x7FFF_FFFF;
                    byte[] payload = new byte[length];
                    in.readFully(payload);
                    if (type == TYPE_SETTINGS && (flags & FLAG_ACK) == 0) {
                        out.write(frame(TYPE_SETTINGS, FLAG_ACK, 0, new byte[0]));
                    } else if (type == TYPE_HEADERS) {
                        weights.add(weight(flags, payload));
                        // 0x88 is ":status: 200", entry 8 of the HPACK static table
                        out.write(frame(TYPE_HEADERS, FLAG_END_STREAM | FLAG_END_HEADERS, stream, new byte[]{(byte) 0x88}));
                    }
                    out.flush();
                }
            } catch (IOException disconnected) {
                // The client closed the connection
            }
        }

        /** The weight byte of a HEADERS frame's priority block, or -1 without the PRIORITY flag. */
        private static int weight(int flags, byte[] payload) {
            if ((flags & FLAG_PRIORITY) == 0) {
                return -1;
            }
            // An optional pad length byte, then 4 bytes of exclusive flag and stream dependency, then the weight
            int padLength = (flags & FLAG_PADDED) != 0 ? 1 : 0;
            return payload[padLength + 4] & 0xFF;
        }

        /** Encodes one HTTP/2 frame. */
        private static byte[] frame(int type, int flags, int stream, byte[] payload) {
            return ByteBuffer.allocate(9 + payload.length)
                    .put((byte) (payload.length >>> 16))
                    .putShort((short) payload.length)
                    .put((byte) type)
                    .put((byte) flags)
                    .putInt(stream)
                    .put(payload)
                    .array();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
