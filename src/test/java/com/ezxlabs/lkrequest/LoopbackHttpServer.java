package com.ezxlabs.lkrequest;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A loopback HTTP/1.1 server for offline tests, keeping connections alive and answering by request path:
 * <ul>
 *   <li>{@code /ok}: 200 with the body {@code ok}</li>
 *   <li>{@code /redirect}: 302 to {@code /ok}</li>
 *   <li>{@code /slow-headers}: 200 after {@link #DELAY}</li>
 *   <li>{@code /stalled-body}: 200 announcing four bytes, sending two at once and two after {@link #DELAY}</li>
 *   <li>{@code /drop-reused}: closes the connection without answering unless the request is the first on its
 *       connection, which gets 200</li>
 * </ul>
 * It counts the connections it accepts and the requests it reads per path.
 */
final class LoopbackHttpServer implements AutoCloseable {

    /** How long {@code /slow-headers} and {@code /stalled-body} keep the client waiting. */
    static final Duration DELAY = Duration.ofMillis(1000);

    private final ServerSocket socket;
    private final AtomicInteger connections = new AtomicInteger();
    private final Map<String, AtomicInteger> requests = new ConcurrentHashMap<>();

    LoopbackHttpServer() throws IOException {
        socket = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().start(this::acceptLoop);
    }

    /** The URL of {@code path} on this server. */
    String url(String path) {
        return "http://127.0.0.1:" + socket.getLocalPort() + path;
    }

    /** The number of connections accepted so far. */
    int connections() {
        return connections.get();
    }

    /** The number of requests for {@code path} read so far, answered or not. */
    int requests(String path) {
        AtomicInteger count = requests.get(path);
        return count == null ? 0 : count.get();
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

    /** Answers the requests of one keep-alive connection until either side closes it. */
    private void serve(Socket connection) {
        try (connection) {
            InputStream in = new BufferedInputStream(connection.getInputStream());
            OutputStream out = connection.getOutputStream();
            int index = 0;
            for (String requestLine = readLine(in); requestLine != null; requestLine = readLine(in)) {
                index++;
                String path = requestLine.split(" ")[1];
                skipHeadersAndBody(in);
                requests.computeIfAbsent(path, p -> new AtomicInteger()).incrementAndGet();
                if (!answer(path, index, out)) {
                    return;
                }
            }
        } catch (IOException | InterruptedException disconnected) {
            // The client closed the connection, or gave up waiting
        }
    }

    /**
     * Writes the answer for {@code path}, the {@code index}-th request of its connection.
     *
     * @return {@code false} to close the connection without answering
     */
    private static boolean answer(String path, int index, OutputStream out) throws IOException, InterruptedException {
        switch (path) {
            case "/redirect" -> write(out, "HTTP/1.1 302 Found\r\nLocation: /ok\r\nContent-Length: 0\r\n\r\n");
            case "/slow-headers" -> {
                Thread.sleep(DELAY);
                write(out, "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok");
            }
            case "/stalled-body" -> {
                write(out, "HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\nab");
                Thread.sleep(DELAY);
                write(out, "cd");
            }
            case "/drop-reused" -> {
                if (index > 1) {
                    return false;
                }
                write(out, "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok");
            }
            default -> write(out, "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\nok");
        }
        return true;
    }

    /** Sends ASCII text at once. */
    private static void write(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    /** Reads past the request headers and any {@code Content-Length} body. */
    private static void skipHeadersAndBody(InputStream in) throws IOException {
        long bodyLength = 0;
        for (String line = readLine(in); line != null && !line.isEmpty(); line = readLine(in)) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).strip().equalsIgnoreCase("content-length")) {
                bodyLength = Long.parseLong(line.substring(colon + 1).strip());
            }
        }
        in.skipNBytes(bodyLength);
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
