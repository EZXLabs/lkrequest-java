package com.ezxlabs.lkrequest.examples;

import com.ezxlabs.lkrequest.Client;
import com.ezxlabs.lkrequest.Response;
import com.ezxlabs.lkrequest.Session;

import java.util.List;
import java.util.Map;

/**
 * Synchronous request example 1: minimal GET.
 *
 * <p>Demonstrates the minimal round trip of "create client -> derive session ->
 * issue GET -> read response", printing the status code, the negotiated HTTP
 * version, a few response headers, and the response body text.
 *
 * <p>Running requires specifying the native library path and enabling external
 * access, for example:
 * <pre>{@code
 * java --enable-native-access=ALL-UNNAMED \
 *   -Dlkrequest.library.path=/path/to/liblkrequest_ffi.dylib \
 *   com.ezxlabs.lkrequest.examples.RequestGetExample
 * }</pre>
 */
public class RequestGetExample {
    public static void main(String[] args) {
        // Client holds shared resources such as the connection pool/TLS; create one per process and let try-with-resources release it automatically
        try (Client client = Client.createDefault();
             Session session = client.newSession()) {

            // Build and synchronously send the GET request; Response must also be closed to release native resources
            try (Response resp = session.get("https://httpbin.org/get").send()) {
                System.out.println("Status      : " + resp.status());
                System.out.println("HTTP version: " + resp.negotiatedVersion());
                System.out.println("Final URL   : " + resp.url());

                // Fetch a single response header (case-insensitive)
                resp.firstHeader("content-type")
                        .ifPresent(ct -> System.out.println("Content-Type: " + ct));

                // Print the first few response headers to avoid flooding the console
                printSomeHeaders(resp.headers(), 5);

                // Response body: decode into text per its charset, then truncate for display
                String text = resp.text();
                System.out.println("Body length : " + text.length());
                System.out.println("Body preview: " + preview(text, 200));
            }
        }
    }

    private static void printSomeHeaders(Map<String, List<String>> headers, int limit) {
        System.out.println("Response headers (first " + limit + "):");
        int shown = 0;
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (shown++ >= limit) {
                break;
            }
            System.out.println("  " + e.getKey() + ": " + String.join(", ", e.getValue()));
        }
    }

    private static String preview(String text, int max) {
        String oneLine = text.replaceAll("\\s+", " ").strip();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "...";
    }
}
