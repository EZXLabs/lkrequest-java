package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.ffi.LkFfi;
import com.ezxlabs.lkrequest.internal.Ffi;
import com.ezxlabs.lkrequest.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Fingerprint preset queries: the preset names supported by the current native library ({@link #names()}), the
 * detail of one preset ({@link #detailJson(String)}, a JSON string that mirrors the library's profile structure) and
 * one preset as a reloadable profile bundle ({@link #exportJson(String)}). {@link #extractTlsProfile(String, byte[])}
 * builds an editable TLS profile from a captured ClientHello instead of a preset.
 */
public final class LkPreset {

    private LkPreset() {
    }

    /** The names of all presets in the loaded library (e.g. {@code chrome_131}, {@code firefox_147}), in library order. */
    public static List<String> names() {
        JsonNode array = Json.parseArray(listJson());
        List<String> names = new ArrayList<>(array.size());
        for (JsonNode name : array) {
            if (!name.isTextual()) {
                throw Json.invalid("preset name must be a string but is " + name.getNodeType());
            }
            names.add(name.textValue());
        }
        return List.copyOf(names);
    }

    /** Detail JSON for the given preset; throws {@link LkException} if the preset does not exist. */
    public static String detailJson(String name) {
        Objects.requireNonNull(name, "name");
        LkRequest.init();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.utf8(arena, name);
            MemorySegment outJson = Ffi.ptrSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_preset_get_detail_json(n, n.byteSize(), outJson, outErr);
            Ffi.check(st, outErr);
            String json = Ffi.cStringOrNull(Ffi.readPtr(outJson));
            return json == null ? "{}" : json;
        }
    }

    /**
     * A built-in preset as a complete profile bundle: a version-2 JSON document holding every layer of the
     * fingerprint, runtime behaviour and protocol policy included, which {@link ClientBuilder#presetJson} and
     * {@link ClientBuilder#presetFile} load back, edited or not. {@link #detailJson} describes a preset; this is meant
     * to be loaded. Throws {@link LkException} if the preset does not exist.
     */
    public static String exportJson(String name) {
        Objects.requireNonNull(name, "name");
        LkRequest.init();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.utf8(arena, name);
            MemorySegment outLen = Ffi.lenSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            // A NULL buffer queries the length; the copy then needs room for the trailing NUL
            Ffi.check(LkFfi.lk_preset_export_json(n, n.byteSize(), MemorySegment.NULL, 0, outLen, outErr), outErr);
            MemorySegment buffer = arena.allocate(Ffi.readLen(outLen) + 1);
            Ffi.check(LkFfi.lk_preset_export_json(n, n.byteSize(), buffer, buffer.byteSize(), outLen, outErr), outErr);
            return Ffi.utf8String(buffer, Ffi.readLen(outLen));
        }
    }

    /**
     * Extracts an editable TLS profile from one captured ClientHello, without network I/O. Pass
     * {@link TlsProfileExtraction#profileJson()} to {@link ClientBuilder#tlsProfileJson(String)} after reading
     * {@link TlsProfileExtraction#requiresReview()}; the whole extraction is not a profile.
     *
     * @param name        the name the profile gets; any string, the empty one included
     * @param clientHello exactly one ClientHello: the handshake message alone, or the complete plaintext TLS records
     *                    that carry it, reassembled from the TCP stream; a PCAP file is not accepted
     * @throws LkException with {@link LkErrorCode#INVALID_ARGUMENT} if {@code clientHello} is not one complete
     *                     ClientHello
     */
    public static TlsProfileExtraction extractTlsProfile(String name, byte[] clientHello) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(clientHello, "clientHello");
        LkRequest.init();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment n = Ffi.utf8(arena, name);
            MemorySegment hello = Ffi.bytes(arena, clientHello);
            MemorySegment outLen = Ffi.lenSlot(arena);
            MemorySegment outErr = Ffi.ptrSlot(arena);
            // A NULL buffer queries the length; the copy then needs room for the trailing NUL
            Ffi.check(LkFfi.lk_tls_profile_extract_json(n, n.byteSize(), hello, hello.byteSize(),
                    MemorySegment.NULL, 0, outLen, outErr), outErr);
            MemorySegment buffer = arena.allocate(Ffi.readLen(outLen) + 1);
            Ffi.check(LkFfi.lk_tls_profile_extract_json(n, n.byteSize(), hello, hello.byteSize(),
                    buffer, buffer.byteSize(), outLen, outErr), outErr);
            return TlsProfileExtraction.fromJson(Ffi.utf8String(buffer, Ffi.readLen(outLen)));
        }
    }

    /** Reads the JSON array of all preset names from native. */
    private static String listJson() {
        LkRequest.init();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment outJson = Ffi.ptrSlot(arena);
            int st = LkFfi.lk_preset_list_json(outJson);
            Ffi.checkNoErr(st, "lk_preset_list_json");
            String json = Ffi.cStringOrNull(Ffi.readPtr(outJson));
            return json == null ? "[]" : json;
        }
    }
}
