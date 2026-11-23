package com.ezxlabs.lkrequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * form / multipart request body tests.
 *
 * <p>The "set succeeds" cases only need native (they run without network); the echo cases require {@code -Dlkrequest.it.network=true}.
 */
class FormMultipartTest {

    private Client client;
    private Session session;

    @BeforeEach
    void setUp() {
        NativeSupport.assumeNativeLoaded();
        client = Client.createDefault();
        session = client.newSession();
    }

    @AfterEach
    void tearDown() {
        if (session != null) {
            session.close();
        }
        if (client != null) {
            client.close();
        }
    }

    /** Setting a form body succeeds and returns this (no network). */
    @Test
    void formSetSucceeds() {
        try (Request req = session.post("https://example.com/")) {
            Map<String, String> fields = new LinkedHashMap<>();
            fields.put("a", "1");
            fields.put("b", "2");
            assertSame(req, req.form(fields));
        }
    }

    /** Setting a multipart body succeeds (including a file part with empty content-type) and returns this (no network). */
    @Test
    void multipartSetSucceeds() {
        try (Request req = session.post("https://example.com/")) {
            MultipartBody body = MultipartBody.builder()
                    .text("field", "zero")
                    .file("upload", "n.bin", "", new byte[]{1, 2, 3})
                    .build();
            assertSame(req, req.multipart(body));
        }
    }

    /** Form echo: postman-echo echoes back the form fields. */
    @Test
    void formUrlEncodedEcho() {
        NativeSupport.assumeNetwork();
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("name", "zero");
        fields.put("lang", "java");
        try (Response resp = session.post("https://postman-echo.com/post").form(fields).send()) {
            assertEquals(200, resp.status());
            String text = resp.text();
            assertTrue(text.contains("zero"));
            assertTrue(text.contains("lang"));
        }
    }

    /** multipart echo: postman-echo echoes text field names/values under form, and under files keys by filename with base64-encoded content. */
    @Test
    void multipartFormDataEcho() {
        NativeSupport.assumeNetwork();
        MultipartBody body = MultipartBody.builder()
                .text("field", "zero")
                .file("upload", "hello.txt", "text/plain",
                        "hello world".getBytes(StandardCharsets.UTF_8))
                .build();
        try (Response resp = session.post("https://postman-echo.com/post").multipart(body).send()) {
            assertEquals(200, resp.status());
            String text = resp.text();
            // Text part: both name and value are echoed under form
            assertTrue(text.contains("field"), () -> "resp=" + text);
            assertTrue(text.contains("zero"));
            // File part: keyed by filename, content echoed as base64 (aGVsbG8gd29ybGQ= is "hello world")
            assertTrue(text.contains("hello.txt"));
            assertTrue(text.contains("aGVsbG8gd29ybGQ="));
        }
    }
}
