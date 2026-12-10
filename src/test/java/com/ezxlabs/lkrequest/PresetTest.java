package com.ezxlabs.lkrequest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fingerprint preset enumeration tests. */
class PresetTest {

    /** The preset list is non-empty and contains chrome-family presets. */
    @Test
    void namesContainChromePresets() {
        NativeSupport.assumeNativeLoaded();
        List<String> names = LkPreset.names();
        assertFalse(names.isEmpty());
        assertTrue(names.stream().anyMatch(n -> n.startsWith("chrome")), () -> "names=" + names);
    }

    /** The detail JSON of a known preset is non-empty. */
    @Test
    void detailJsonForKnownPreset() {
        NativeSupport.assumeNativeLoaded();
        String json = LkPreset.detailJson("chrome_148");
        assertNotNull(json);
        assertFalse(json.isBlank());
    }

    /** An unknown preset throws LkException. */
    @Test
    void detailJsonForUnknownThrows() {
        NativeSupport.assumeNativeLoaded();
        assertThrows(LkException.class, () -> LkPreset.detailJson("definitely_not_a_preset_9999"));
    }

    /** {@link LkPreset#names()} lists the presets the library ships, once each, in an immutable list. */
    @Test
    void namesListKnownPresets() {
        NativeSupport.assumeNativeLoaded();
        List<String> names = LkPreset.names();
        assertTrue(names.containsAll(List.of("chrome_144", "chrome_154", "firefox_156")), () -> "names=" + names);
        assertEquals(names.size(), new HashSet<>(names).size(), () -> "duplicates in " + names);
        assertThrows(UnsupportedOperationException.class, () -> names.add("x"));
    }

    /** The presets added upstream in 0.2.2–0.2.3 are listed and each can build a client. */
    @Test
    void newPresetsAvailable() {
        NativeSupport.assumeNativeLoaded();
        List<String> names = LkPreset.names();
        for (String name : List.of("chrome_152", "chrome_153", "chrome_154", "firefox_156")) {
            assertTrue(names.contains(name), () -> name + " missing from " + names);
            try (Client client = Client.create(name)) {
                assertNotNull(client);
            }
        }
    }

    /** chrome_154 keeps Chrome 153's whole fingerprint; only the names differ. */
    @Test
    void chrome154MatchesChrome153ExceptName() throws Exception {
        NativeSupport.assumeNativeLoaded();
        assertEquals(withoutNames(detail("chrome_153")), withoutNames(detail("chrome_154")));
    }

    /**
     * chrome_155 (upstream after 0.2.3) keeps Chrome 154's TLS and H2 fingerprint, header order, QUIC transport
     * parameters and H3 SETTINGS. Since upstream 0.2.4 its QUIC profile also turns on Chrome 155's HTTP/3 and
     * packetization behaviour (per-request priority updates, Chrome loss and PTO timing), so the rest of that profile
     * is not compared; since 0.2.5 it sends its trust anchor IDs in one sorted order where chrome_154 shuffles them, so
     * they are compared as a set.
     */
    @Test
    void chrome155ExtendsChrome154() throws Exception {
        assumePreset("chrome_155");
        try (Client client = Client.create("chrome_155")) {
            assertNotNull(client);
        }
        ObjectNode chrome154 = withoutTrustAnchorOrder(withoutNames(detail("chrome_154")));
        ObjectNode chrome155 = withoutTrustAnchorOrder(withoutNames(detail("chrome_155")));
        JsonNode quic154 = chrome154.remove("quic_profile");
        JsonNode quic155 = chrome155.remove("quic_profile");
        assertEquals(chrome154, chrome155);
        assertEquals(quic154.path("transport_params"), quic155.path("transport_params"));
        assertEquals(quic154.path("h3").path("settings"), quic155.path("h3").path("settings"));
    }

    /**
     * chrome_156 (upstream after 0.2.4) keeps Chrome 155's whole fingerprint, QUIC profile included. Libraries before
     * upstream 0.2.5 shuffle the trust anchor IDs of both and list them in different orders, so the IDs are compared
     * as a set; {@code TrustAnchorTest} checks the order they go out in.
     */
    @Test
    void chrome156MatchesChrome155ExceptName() throws Exception {
        assumePreset("chrome_156");
        try (Client client = Client.create("chrome_156")) {
            assertNotNull(client);
        }
        assertEquals(withoutTrustAnchorOrder(withoutNames(detail("chrome_155"))),
                withoutTrustAnchorOrder(withoutNames(detail("chrome_156"))));
    }

    /**
     * chrome_157 (upstream 0.2.5) keeps Chrome 156's whole fingerprint, QUIC profile included; the trust anchor IDs are
     * compared as a set because libraries before 0.2.5 shuffle chrome_156's.
     */
    @Test
    void chrome157MatchesChrome156ExceptName() throws Exception {
        assumePreset("chrome_157");
        try (Client client = Client.create("chrome_157")) {
            assertNotNull(client);
        }
        assertEquals(withoutTrustAnchorOrder(withoutNames(detail("chrome_156"))),
                withoutTrustAnchorOrder(withoutNames(detail("chrome_157"))));
    }

    /**
     * chrome_158 (Chrome 158.0.8127.37, added after 0.2.5) keeps every layer of chrome_157, its sorted trust anchor
     * IDs included; only the names differ.
     */
    @Test
    void chrome158MatchesChrome157ExceptName() throws Exception {
        assumePreset("chrome_158");
        try (Client client = Client.create("chrome_158")) {
            assertNotNull(client);
        }
        assertEquals(withoutNames(detail("chrome_157")), withoutNames(detail("chrome_158")));
    }

    /**
     * chrome_159 (Windows Chrome 159.0.8154.59, upstream 0.3.1) keeps every layer of chrome_158; only the names
     * differ.
     */
    @Test
    void chrome159MatchesChrome158ExceptName() throws Exception {
        assumePreset("chrome_159");
        try (Client client = Client.create("chrome_159")) {
            assertNotNull(client);
        }
        assertEquals(withoutNames(detail("chrome_158")), withoutNames(detail("chrome_159")));
    }

    /**
     * The default client, a builder without a preset and the {@code "default"} alias all use chrome_155 (upstream
     * moved the default off chrome_144); chrome_144 stays available by name.
     */
    @Test
    void defaultClientsUseChrome155() {
        assumePreset("chrome_155");
        String chrome155 = fingerprint(Client.create("chrome_155"));
        assertEquals(chrome155, fingerprint(Client.createDefault()));
        assertEquals(chrome155, fingerprint(Client.builder().build()));
        assertEquals(chrome155, fingerprint(Client.create("default")));
        assertNotEquals(chrome155, fingerprint(Client.create("chrome_144")));
        assertNotEquals(chrome155, fingerprint(Client.create("chrome_154")));
    }

    /** firefox_156 drops two ECDSA CBC suites and both FFDHE groups, uses AES-128-GCM ECH GREASE, and has no QUIC profile. */
    @Test
    void firefox156DiffersFromFirefox147() throws Exception {
        NativeSupport.assumeNativeLoaded();
        List<Integer> cbcSuites = List.of(0xC009, 0xC00A);
        List<Integer> ffdheGroups = List.of(0x0100, 0x0101);
        JsonNode ff147 = detail("firefox_147").path("tls_profile");
        JsonNode ff156 = detail("firefox_156");
        JsonNode tls = ff156.path("tls_profile");

        // Guard against a vacuous pass: the removed values must exist in the predecessor
        assertTrue(ints(ff147.path("cipher_suites")).containsAll(cbcSuites));
        assertTrue(ints(ff147.path("supported_groups")).containsAll(ffdheGroups));

        assertTrue(ints(tls.path("cipher_suites")).stream().noneMatch(cbcSuites::contains));
        assertTrue(ints(tls.path("supported_groups")).stream().noneMatch(ffdheGroups::contains));
        assertEquals(1, tls.path("ech").path("aead_id").asInt());
        assertTrue(ff156.path("quic_profile").isNull());
    }

    /** Since upstream 0.2.4 the H2 profile names the first client stream: 3 for firefox_156, as Firefox 156 does, 1 elsewhere. */
    @Test
    void initialStreamIdFollowsBrowser() throws Exception {
        NativeSupport.assumeLibraryAtLeast("0.2.4");
        for (String name : LkPreset.names()) {
            JsonNode streamId = detail(name).path("h2_profile").path("initial_stream_id");
            assertEquals(name.equals("firefox_156") ? 3 : 1, streamId.asInt(-1), name);
        }
    }

    /** Skips the current test when the loaded library predates preset {@code name}. */
    private static void assumePreset(String name) {
        NativeSupport.assumeNativeLoaded();
        Assumptions.assumeTrue(LkPreset.names().contains(name),
                () -> "native library lacks preset " + name + ", skipping");
    }

    /** Reads a client's active fingerprint and closes the client. */
    private static String fingerprint(Client client) {
        try (client) {
            return client.fingerprintInfoJson();
        }
    }

    /** Parses a preset's detail JSON. */
    private static JsonNode detail(String name) throws Exception {
        return new ObjectMapper().readTree(LkPreset.detailJson(name));
    }

    /** Drops the preset-level and TLS-profile names, the only fields expected to differ between identical fingerprints. */
    private static ObjectNode withoutNames(JsonNode preset) {
        ObjectNode copy = preset.deepCopy();
        copy.remove("name");
        ((ObjectNode) copy.path("tls_profile")).remove("name");
        return copy;
    }

    /**
     * Sorts the IDs of the trust anchor extension and drops its {@code shuffle} flag in place, so that only the set of
     * IDs is compared.
     */
    private static ObjectNode withoutTrustAnchorOrder(ObjectNode preset) {
        for (JsonNode extension : preset.path("tls_profile").path("extensions")) {
            JsonNode source = extension.path("source");
            if (source.path("type").asText().equals("trust_anchor_ids")) {
                ((ObjectNode) source).remove("shuffle");
                ArrayNode ids = (ArrayNode) source.path("ids");
                List<JsonNode> sorted = new ArrayList<>();
                ids.forEach(sorted::add);
                sorted.sort(Comparator.comparing(JsonNode::asText));
                ids.removeAll().addAll(sorted);
            }
        }
        return preset;
    }

    /** Collects a JSON integer array. */
    private static List<Integer> ints(JsonNode array) {
        List<Integer> values = new ArrayList<>();
        array.forEach(v -> values.add(v.asInt()));
        return values;
    }
}
