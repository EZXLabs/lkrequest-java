package com.ezxlabs.lkrequest.examples;

import com.ezxlabs.lkrequest.Client;
import com.ezxlabs.lkrequest.Response;
import com.ezxlabs.lkrequest.Session;

/**
 * Synchronous request example two: POST JSON with a fingerprint preset.
 *
 * <p>Demonstrates "create a client with a Chrome fingerprint preset -> set custom headers/query
 * parameters -> submit a JSON body -> validate the status code and read the echo". The target is
 * httpbin.org/post, which echoes the received request verbatim for easy verification.
 *
 * <p>Run the same way as {@link RequestGetExample}.
 */
public final class RequestPostJsonExample {

    private RequestPostJsonExample() {
    }

    /** Program entry point: send a synchronous POST JSON with a fingerprint preset and print the echo. */
    public static void main(String[] args) {
        // Create the client with a fingerprint preset so the TLS/HTTP2 fingerprint closely matches real Chrome
        try (Client client = Client.create("chrome_148");
             Session session = client.newSession()) {

            // Fluent configuration: custom header + query parameter + JSON body, then send() dispatches synchronously
            try (Response resp = session.post("https://httpbin.org/post")
                    .header("x-demo", "lkrequest")
                    .query("from", "sync-example")
                    .json("""
                            {"name":"Zero","lang":"java","async":false}
                            """)
                    .send()) {

                // 4xx/5xx throws LkException directly; on success returns itself for chaining
                resp.errorForStatus();

                System.out.println("Status code       : " + resp.status());
                System.out.println("Negotiated version: " + resp.negotiatedVersion());
                // httpbin echoes the request body, headers, and parameters back in the response JSON
                System.out.println("Echoed content    :\n" + resp.text());
            }
        }
    }
}
