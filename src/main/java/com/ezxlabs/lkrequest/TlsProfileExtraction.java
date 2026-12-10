package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * An editable TLS profile taken from one captured ClientHello by {@link LkPreset#extractTlsProfile(String, byte[])},
 * with the fields it was built from and what a single capture cannot establish.
 *
 * <p>The profile sends the captured extensions in their captured order on every connection, with the generic
 * ClientHello style and the default session resumption, since one capture establishes none of these; it is not a
 * byte-for-byte copy of the capture. Read {@link #requiresReview()} before reusing it: one ClientHello does not show
 * whether a browser shuffles its extensions per connection, how its padding varies or whether its ECH is GREASE.
 * Capture a connection made to a host name: a ClientHello sent to an IP address has no {@code server_name}
 * extension, and neither has a profile extracted from it, which servers that need SNI reject.
 *
 * @param profileJson    the editable TLS profile, the document {@link ClientBuilder#tlsProfileJson(String)} takes,
 *                       named with the name given to the extraction
 * @param observedJson   the ClientHello's fields as captured, GREASE values included: protocol version, session ID
 *                       length, cipher suites, compression methods, and each extension's type and raw payload in the
 *                       order sent
 * @param requiresReview what one capture cannot establish, one note per profile field to check before reuse
 */
public record TlsProfileExtraction(String profileJson, String observedJson, List<ReviewNote> requiresReview) {

    /** Checks the components and freezes the note list. */
    public TlsProfileExtraction {
        Objects.requireNonNull(profileJson, "profileJson");
        Objects.requireNonNull(observedJson, "observedJson");
        requiresReview = List.copyOf(requiresReview);
    }

    /**
     * A profile field that one capture cannot establish.
     *
     * @param field  the profile field or extension concerned, such as {@code trust_anchor_ids.shuffle} or
     *               {@code extensions.0xfe0d}
     * @param reason why it needs review
     */
    public record ReviewNote(String field, String reason) {

        /** Checks that both parts are present. */
        public ReviewNote {
            Objects.requireNonNull(field, "field");
            Objects.requireNonNull(reason, "reason");
        }
    }

    /** Splits the extraction document native returns into its parts. */
    static TlsProfileExtraction fromJson(String json) {
        JsonNode root = Json.parseObject(json);
        List<ReviewNote> notes = new ArrayList<>();
        for (JsonNode note : Json.objectList(root, "requires_review")) {
            notes.add(new ReviewNote(Json.text(note, "field"), Json.text(note, "reason")));
        }
        return new TlsProfileExtraction(Json.objectText(root, "profile"), Json.objectText(root, "observed"), notes);
    }
}
