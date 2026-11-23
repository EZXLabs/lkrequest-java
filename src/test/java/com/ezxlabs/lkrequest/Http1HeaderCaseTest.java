package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ClientBuilder#http1TitleCaseHeaders}, ported from upstream's FFI and HTTP/1 header-case tests: a loopback
 * HTTP/1.1 server records each request's header names as spelled on the wire. Offline; skips on libraries that predate
 * the setter.
 */
class Http1HeaderCaseTest {

    private static final String SETTER = "lk_client_builder_set_http1_title_case_headers";

    /** Skips on libraries that predate the setter. */
    @BeforeEach
    void requireSetter() {
        NativeSupport.assumeSymbol(SETTER);
    }

    /**
     * Names go out in Title-Case by default or when enabled and in lowercase when disabled, default headers included;
     * the last call wins, Host stays capitalized and values are sent as given.
     */
    @Test
    void namesFollowSetting() throws Exception {
        try (H1Server server = new H1Server()) {
            for (Boolean titleCase : new Boolean[]{null, false, true}) {
                ClientBuilder builder = Client.builder().addDefaultHeader("X-Default", "Keep-MiXeD");
                if (titleCase != null) {
                    builder.http1TitleCaseHeaders(!titleCase).http1TitleCaseHeaders(titleCase);
                }
                try (Client client = builder.build();
                     Session session = client.newSession()) {
                    send(session.get(server.url()).header("x-MIXED", "Value-MiXeD"));
                }
                List<Header> headers = server.nextHeaders();
                boolean expectTitleCase = titleCase == null || titleCase;
                String message = "titleCase=" + titleCase + ", headers=" + headers;
                assertTrue(headers.contains(new Header(expectTitleCase ? "X-Default" : "x-default", "Keep-MiXeD")), message);
                assertTrue(headers.contains(new Header(expectTitleCase ? "X-Mixed" : "x-mixed", "Value-MiXeD")), message);
                for (Header header : headers) {
                    String expected = expectTitleCase || header.name().equalsIgnoreCase("host")
                            ? titleCase(header.name()) : header.name().toLowerCase(Locale.ROOT);
                    assertEquals(expected, header.name(), message);
                }
            }
        }
    }

    /**
     * Lowercase covers generated headers and streaming requests on a preconnected, then reused, connection, with
     * {@code Host} capitalized on every request rather than only the first.
     */
    @Test
    void lowercaseCoversEveryRequestPath() throws Exception {
        try (H1Server server = new H1Server();
             Client client = Client.builder().http1TitleCaseHeaders(false).build();
             Session session = client.newSession()) {
            session.preconnect(server.url());

            send(session.post(server.url()).text("x=1"));
            List<Header> post = server.nextHeaders();
            assertLowercase(post);
            assertTrue(post.contains(new Header("content-length", "3")), post::toString);

            send(session.get(server.url()));
            assertLowercase(server.nextHeaders());
            try (StreamingResponse resp = session.get(server.url()).sendStreaming()) {
                assertEquals(200, resp.status());
            }
            assertLowercase(server.nextHeaders());
            assertEquals(1, server.connections(), "every request reuses the preconnected connection");
        }
    }

    /** Sends a request and checks that it succeeded. */
    private static void send(Request request) {
        try (Response resp = request.send()) {
            assertEquals(200, resp.status());
        }
    }

    /** Checks that a request carried {@code Host} and that every other name is lowercase. */
    private static void assertLowercase(List<Header> headers) {
        assertTrue(headers.stream().anyMatch(h -> h.name().equals("Host")), headers::toString);
        for (Header header : headers) {
            if (!header.name().equals("Host")) {
                assertEquals(header.name().toLowerCase(Locale.ROOT), header.name(), headers::toString);
            }
        }
    }

    /** {@code name} in Title-Case, such as {@code Content-Length}. */
    private static String titleCase(String name) {
        StringBuilder out = new StringBuilder(name.length());
        boolean upper = true;
        for (char c : name.toCharArray()) {
            out.append(upper ? Character.toUpperCase(c) : Character.toLowerCase(c));
            upper = c == '-';
        }
        return out.toString();
    }

    /** One request header as it arrived on the wire. */
    private record Header(String name, String value) {
    }

    /** A loopback HTTP/1.1 server that answers every request with an empty 200 and records its headers. */
    private static final class H1Server implements AutoCloseable {

        private final ServerSocket socket;
        private final BlockingQueue<List<Header>> requests = new LinkedBlockingQueue<>();
        private final AtomicInteger connections = new AtomicInteger();

        H1Server() throws IOException {
            socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
            Thread.ofVirtual().start(this::acceptLoop);
        }

        /** A URL on the server. */
        String url() {
            return "http://127.0.0.1:" + socket.getLocalPort() + "/header-case";
        }

        /** The headers of the next request received. */
        List<Header> nextHeaders() throws InterruptedException {
            List<Header> headers = requests.poll(5, TimeUnit.SECONDS);
            assertNotNull(headers, "no request received");
            return headers;
        }

        /** The number of connections accepted so far. */
        int connections() {
            return connections.get();
        }

        /** Serves each connection on its own virtual thread until the server closes. */
        private void acceptLoop() {
            while (true) {
                try {
                    Socket connection = socket.accept();
                    connections.incrementAndGet();
                    Thread.ofVirtual().start(() -> serve(connection));
                } catch (IOException closed) {
                    return;
                }
            }
        }

        /** Answers the requests of one keep-alive connection until the client closes it. */
        private void serve(Socket connection) {
            try (connection) {
                InputStream in = new BufferedInputStream(connection.getInputStream());
                OutputStream out = connection.getOutputStream();
                while (readLine(in) != null) { // the request line
                    List<Header> headers = new ArrayList<>();
                    long bodyLength = 0;
                    for (String line = readLine(in); line != null && !line.isEmpty(); line = readLine(in)) {
                        int colon = line.indexOf(':');
                        Header header = new Header(line.substring(0, colon), line.substring(colon + 1).strip());
                        headers.add(header);
                        if (header.name().equalsIgnoreCase("content-length")) {
                            bodyLength = Long.parseLong(header.value());
                        }
                    }
                    in.skipNBytes(bodyLength);
                    requests.add(headers);
                    out.write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    out.flush();
                }
            } catch (IOException disconnected) {
                // The client closed the connection
            }
        }

        /** Reads one line without its line ending, or {@code null} at the end of the stream. */
        private static String readLine(InputStream in) throws IOException {
            StringBuilder line = new StringBuilder();
            for (int b = in.read(); b != -1; b = in.read()) {
                if (b == '\n') {
                    int end = line.length() - 1;
                    return end >= 0 && line.charAt(end) == '\r' ? line.substring(0, end) : line.toString();
                }
                line.append((char) b);
            }
            return line.isEmpty() ? null : line.toString();
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}
