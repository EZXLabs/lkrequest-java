package com.ezxlabs.lkrequest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link LkPreset#extractTlsProfile(String, byte[])} on ClientHellos captured from the library's own handshakes at a
 * loopback socket, and {@link TlsProfileExtraction#fromJson(String)} on hand-written documents. Offline; the native
 * tests skip on libraries that predate extraction.
 */
class TlsProfileExtractionTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** The note every extraction carries: one capture establishes no style, shuffling or resumption policy. */
    private static final String POLICY_NOTE = "tls_client_hello_style/randomization/session_resumption";
    /** The marker that stands in for any GREASE value when comparing captures. */
    private static final int GREASE = -1;

    /**
     * The extraction names the profile, keeps the captured cipher suites and extensions as they were sent, and notes
     * what one capture cannot establish, Chrome's unshuffled trust anchor IDs included.
     */
    @Test
    void extractsTheCapturedClientHello() throws Exception {
        requireExtraction();
        assertTrue(LkRequest.featureSupported("tls-profile-extraction"));
        byte[] hello = capture(Client.builder().preset("chrome_159"));
        TlsProfileExtraction extraction = LkPreset.extractTlsProfile("captured", hello);

        assertEquals("captured", MAPPER.readTree(extraction.profileJson()).path("name").asText());
        JsonNode observed = MAPPER.readTree(extraction.observedJson());
        assertEquals(cipherSuites(hello), ints(observed.path("cipher_suites")));
        List<Integer> types = new ArrayList<>();
        observed.path("extensions").forEach(e -> types.add(e.path("extension_type").asInt()));
        assertEquals(extensionTypes(hello), types);

        List<String> fields = extraction.requiresReview().stream().map(TlsProfileExtraction.ReviewNote::field).toList();
        assertTrue(fields.containsAll(List.of(POLICY_NOTE, "trust_anchor_ids.shuffle")), () -> "notes: " + fields);
        extraction.requiresReview().forEach(note -> assertFalse(note.reason().isBlank(), note::field));
    }

    /**
     * A client given the profile sends the captured cipher suites and extensions in the captured order on every
     * connection, where the preset shuffles its extensions; only GREASE values change.
     */
    @Test
    void profileReplaysTheCapturedOrder() throws Exception {
        requireExtraction();
        byte[] hello = capture(Client.builder().preset("chrome_159"));
        String profile = LkPreset.extractTlsProfile("captured", hello).profileJson();
        for (int i = 0; i < 2; i++) {
            byte[] replayed = capture(Client.builder().tlsProfileJson(profile));
            assertEquals(withoutGrease(cipherSuites(hello)), withoutGrease(cipherSuites(replayed)));
            assertEquals(withoutGrease(extensionTypes(hello)), withoutGrease(extensionTypes(replayed)));
        }
    }

    /** The handshake message without its record header gives the same extraction, and the profile takes any name. */
    @Test
    void acceptsTheBareHandshakeAndAnyName() throws Exception {
        requireExtraction();
        byte[] record = capture(Client.builder());
        byte[] handshake = Arrays.copyOfRange(record, 5, record.length);
        assertEquals(LkPreset.extractTlsProfile("captured", record), LkPreset.extractTlsProfile("captured", handshake));
        for (String name : List.of("", "Chrome on Windows")) {
            String profile = LkPreset.extractTlsProfile(name, record).profileJson();
            assertEquals(name, MAPPER.readTree(profile).path("name").asText());
        }
    }

    /** Input that is not exactly one complete ClientHello fails with INVALID_ARGUMENT; nulls fail before native. */
    @Test
    void rejectsInputThatIsNotOneClientHello() throws Exception {
        requireExtraction();
        byte[] record = capture(Client.builder());
        List<byte[]> invalid = List.of(
                new byte[0],
                "GET / HTTP/1.1\r\nHost: example\r\n\r\n".getBytes(StandardCharsets.US_ASCII),
                Arrays.copyOf(record, record.length - 7));
        for (byte[] input : invalid) {
            LkException e = assertThrows(LkException.class, () -> LkPreset.extractTlsProfile("captured", input));
            assertEquals(LkErrorCode.INVALID_ARGUMENT, e.errorCode(), e::getMessage);
        }
        assertThrows(NullPointerException.class, () -> LkPreset.extractTlsProfile(null, record));
        assertThrows(NullPointerException.class, () -> LkPreset.extractTlsProfile("captured", null));
    }

    /** The document splits into its two objects, kept as JSON, and immutable notes; a missing part is an error. */
    @Test
    void fromJsonSplitsTheDocument() throws Exception {
        TlsProfileExtraction extraction = TlsProfileExtraction.fromJson("{\"profile\":{\"name\":\"p\",\"grease\":true},"
                + "\"observed\":{\"cipher_suites\":[4865]},"
                + "\"requires_review\":[{\"field\":\"extensions.0x0015\",\"reason\":\"padding\"}]}");
        assertEquals(MAPPER.readTree("{\"name\":\"p\",\"grease\":true}"), MAPPER.readTree(extraction.profileJson()));
        assertEquals(MAPPER.readTree("{\"cipher_suites\":[4865]}"), MAPPER.readTree(extraction.observedJson()));
        assertEquals(List.of(new TlsProfileExtraction.ReviewNote("extensions.0x0015", "padding")),
                extraction.requiresReview());
        assertThrows(UnsupportedOperationException.class, () -> extraction.requiresReview().clear());
        assertThrows(IllegalStateException.class,
                () -> TlsProfileExtraction.fromJson("{\"observed\":{},\"requires_review\":[]}"));
        assertThrows(IllegalStateException.class,
                () -> TlsProfileExtraction.fromJson("{\"profile\":{},\"observed\":{},\"requires_review\":[\"x\"]}"));
    }

    /** Skips on libraries without extraction. */
    private static void requireExtraction() {
        NativeSupport.assumeSymbol("lk_tls_profile_extract_json");
    }

    /**
     * Sends one request from a client built from {@code builder} to a loopback socket that reads the first TLS record
     * and hangs up, and returns that record: the client's whole ClientHello, which fits in one.
     */
    private static byte[] capture(ClientBuilder builder) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress())) {
            CompletableFuture<byte[]> record = CompletableFuture.supplyAsync(() -> readRecord(server));
            try (Client client = builder.verify(false).build();
                 Session session = client.newSession()) {
                session.get("https://127.0.0.1:" + server.getLocalPort() + "/").send().close();
            } catch (LkException hungUp) {
                // Expected: the socket closes instead of answering
            }
            return record.get(10, TimeUnit.SECONDS);
        }
    }

    /** Accepts one connection and reads one whole TLS record from it, header included. */
    private static byte[] readRecord(ServerSocket server) {
        try (Socket connection = server.accept()) {
            DataInputStream in = new DataInputStream(connection.getInputStream());
            byte[] header = new byte[5];
            in.readFully(header);
            byte[] record = Arrays.copyOf(header, 5 + u16(header, 3));
            in.readFully(record, 5, record.length - 5);
            return record;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The cipher suites of the ClientHello in {@code record}, in the order sent. */
    private static List<Integer> cipherSuites(byte[] record) {
        int p = suitesOffset(record);
        List<Integer> suites = new ArrayList<>();
        for (int i = 0; i < u16(record, p); i += 2) {
            suites.add(u16(record, p + 2 + i));
        }
        return suites;
    }

    /** The extension types of the ClientHello in {@code record}, in the order sent. */
    private static List<Integer> extensionTypes(byte[] record) {
        int p = suitesOffset(record);
        p += 2 + u16(record, p);                    // cipher_suites
        p += 1 + (record[p] & 0xFF);                // legacy_compression_methods
        int end = p + 2 + u16(record, p);
        List<Integer> types = new ArrayList<>();
        for (p += 2; p + 4 <= end; p += 4 + u16(record, p + 2)) {
            types.add(u16(record, p));
        }
        return types;
    }

    /** The offset of the cipher suite list in a ClientHello record. */
    private static int suitesOffset(byte[] record) {
        int p = 5 + 4 + 2 + 32;                     // record header, handshake header, legacy_version, random
        return p + 1 + (record[p] & 0xFF);          // legacy_session_id
    }

    /** {@code values} with every GREASE value (0x?A?A with equal bytes) replaced by {@link #GREASE}. */
    private static List<Integer> withoutGrease(List<Integer> values) {
        return values.stream().map(v -> (v & 0x0F0F) == 0x0A0A && (v >> 8) == (v & 0xFF) ? GREASE : v).toList();
    }

    /** The integers of a JSON array. */
    private static List<Integer> ints(JsonNode array) {
        List<Integer> values = new ArrayList<>();
        array.forEach(v -> values.add(v.asInt()));
        return values;
    }

    /** The big-endian 16-bit value at {@code offset}. */
    private static int u16(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
    }
}
