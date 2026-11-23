package com.ezxlabs.lkrequest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Profile bundles ({@link LkPreset#exportJson}, {@link ClientBuilder#presetJson}, {@link ClientBuilder#presetFile})
 * and single-layer profiles ({@link ClientBuilder#tlsProfileJson} and friends), checked through
 * {@link Client#fingerprintInfoJson()}, after upstream's FFI profile tests. Offline; skips on libraries that predate
 * bundles.
 */
class ProfileBundleTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Skips on libraries that predate profile bundles. */
    @BeforeEach
    void requireBundles() {
        NativeSupport.assumeSymbol("lk_preset_export_json");
    }

    /** Every preset exported and loaded back, from a string and from a file, gives its own fingerprint. */
    @Test
    void everyPresetSurvivesExportAndReload(@TempDir Path dir) throws Exception {
        List<String> names = LkPreset.names();
        for (String name : names) {
            String bundle = LkPreset.exportJson(name);
            JsonNode expected = fingerprint(Client.create(name));
            String base = name.equals("firefox_147") ? "chrome_155" : "firefox_147";
            assertEquals(expected, fingerprint(Client.builder().preset(base).presetJson(bundle).build()), name);

            Path file = dir.resolve(name + ".json");
            Files.writeString(file, bundle);
            assertEquals(expected, fingerprint(Client.builder().preset(base).presetFile(file.toString()).build()), name);
        }
        assertTrue(names.contains("chrome_158"), names::toString);
    }

    /**
     * A rejected bundle throws with the reason and the JSON path in {@link LkException#presetError()} and leaves the
     * builder as it was; an unknown preset cannot be exported, and an empty document never reaches native.
     */
    @Test
    void rejectedBundlesSayWhy() throws Exception {
        String chrome = LkPreset.exportJson("chrome_157");
        ObjectNode unknownField = (ObjectNode) MAPPER.readTree(chrome);
        unknownField.put("bogus", 1);

        ClientBuilder builder = Client.builder().preset("firefox_147").presetJson(chrome);
        assertPresetError(LkErrorCode.INVALID_CONFIG, "unknown_field", "/bogus",
                () -> builder.presetJson(MAPPER.writeValueAsString(unknownField)));
        assertPresetError(LkErrorCode.INVALID_CONFIG, "invalid_json", "/", () -> builder.presetJson("{\"format\":"));
        assertPresetError(LkErrorCode.IO, "io", "/", () -> builder.presetFile("/nonexistent/lkrequest/bundle.json"));
        assertThrows(IllegalArgumentException.class, () -> builder.presetJson(""));
        assertEquals(fingerprint(Client.create("chrome_157")), fingerprint(builder.build()), "the last good bundle stays");

        LkException unknown = assertThrows(LkException.class, () -> LkPreset.exportJson("no_such_preset"));
        assertEquals(Optional.empty(), unknown.presetError());
    }

    /** Clearing the bundle, or naming a preset, brings the named preset back. */
    @Test
    void clearingTheBundleRestoresTheNamedPreset() {
        String chrome = LkPreset.exportJson("chrome_157");
        JsonNode firefox = fingerprint(Client.create("firefox_147"));
        assertEquals(firefox, fingerprint(Client.builder().preset("firefox_147").presetJson(chrome)
                .clearPresetBundle().build()));
        assertEquals(firefox, fingerprint(Client.builder().presetJson(chrome).preset("firefox_147").build()));
    }

    /**
     * A TLS or HTTP/2 profile, in the form the fingerprint reports it, replaces that layer whether it comes before or
     * after the preset, leaves the other layers alone, survives a rejected replacement and can be cleared.
     */
    @Test
    void singleLayersOverrideThePreset() throws Exception {
        JsonNode chrome = fingerprint(Client.create("chrome_157"));
        JsonNode firefox = fingerprint(Client.create("firefox_147"));
        String tls = MAPPER.writeValueAsString(chrome.get("tls"));
        String h2 = MAPPER.writeValueAsString(chrome.get("h2"));

        JsonNode mixed = fingerprint(Client.builder().tlsProfileJson(tls).preset("firefox_147").h2ProfileJson(h2).build());
        assertEquals(chrome.get("tls"), mixed.get("tls"));
        assertEquals(chrome.get("h2"), mixed.get("h2"));
        assertEquals(firefox.get("tcp"), mixed.get("tcp"));
        assertEquals(firefox.get("quic"), mixed.get("quic"));

        ClientBuilder builder = Client.builder().preset("firefox_147").tlsProfileJson(tls).h2ProfileJson(h2);
        assertInvalidArgument(() -> builder.tlsProfileJson("{\"bogus\":1}"));
        assertInvalidArgument(() -> builder.h2ProfileJson("{\"bogus\":1}"));
        assertThrows(IllegalArgumentException.class, () -> builder.tlsProfileJson(""));
        assertThrows(IllegalArgumentException.class, () -> builder.h2ProfileJson(""));
        JsonNode kept = fingerprint(builder.build());
        assertEquals(chrome.get("tls"), kept.get("tls"));
        assertEquals(chrome.get("h2"), kept.get("h2"));

        JsonNode cleared = fingerprint(Client.builder().preset("firefox_147").tlsProfileJson(tls).h2ProfileJson(h2)
                .clearTlsProfile().clearH2Profile().build());
        assertEquals(firefox, cleared);
    }

    /**
     * QUIC gets its own TLS profile, can be told to use the TCP one (reported as {@code null}), and goes back to the
     * preset's when cleared. Needs a library with {@code quic-h3}.
     */
    @Test
    void quicTlsProfileChoices() throws Exception {
        Assumptions.assumeTrue(LkRequest.featureSupported("quic-tls-profile-json"), "library lacks quic-h3");
        JsonNode chrome = fingerprint(Client.create("chrome_157"));
        assertTrue(chrome.get("quic_tls").isObject(), "chrome_157 carries a separate QUIC TLS profile");
        String quicTls = MAPPER.writeValueAsString(chrome.get("quic_tls"));

        assertEquals(chrome.get("quic_tls"),
                fingerprint(Client.builder().preset("firefox_147").quicTlsProfileJson(quicTls).build()).get("quic_tls"));
        assertTrue(fingerprint(Client.builder().preset("chrome_157").useTcpTlsProfileForQuic().build())
                .get("quic_tls").isNull());
        assertEquals(chrome, fingerprint(Client.builder().preset("chrome_157").useTcpTlsProfileForQuic()
                .clearQuicTlsProfile().build()));

        ClientBuilder builder = Client.builder().preset("firefox_147").quicTlsProfileJson(quicTls);
        assertInvalidArgument(() -> builder.quicTlsProfileJson("{\"bogus\":1}"));
        assertThrows(IllegalArgumentException.class, () -> builder.quicTlsProfileJson(""));
        assertEquals(chrome.get("quic_tls"), fingerprint(builder.build()).get("quic_tls"));
        assertNotEquals(chrome.get("tls"), chrome.get("quic_tls"), "the two chrome TLS profiles differ");
    }

    /** Checks that {@code call} throws a preset error with the given code, reason and path. */
    private static void assertPresetError(LkErrorCode errorCode, String code, String path,
                                          Executable call) {
        LkException e = assertThrows(LkException.class, call);
        assertEquals(errorCode, e.errorCode(), e::getMessage);
        LkException.PresetError error = e.presetError().orElseThrow();
        assertEquals(code, error.code(), error::toString);
        assertEquals(path, error.path(), error::toString);
        assertTrue(e.getMessage().contains(error.message()), e::getMessage);
    }

    /** Checks that {@code call} throws {@link LkErrorCode#INVALID_ARGUMENT}, as the profile setters report rejection. */
    private static void assertInvalidArgument(Executable call) {
        assertEquals(LkErrorCode.INVALID_ARGUMENT, assertThrows(LkException.class, call).errorCode());
    }

    /** The parsed fingerprint of a client, which is closed afterwards. */
    private static JsonNode fingerprint(Client client) {
        try (client) {
            return MAPPER.readTree(client.fingerprintInfoJson());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
