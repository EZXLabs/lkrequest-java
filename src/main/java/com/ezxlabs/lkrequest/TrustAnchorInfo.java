package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The Trust Anchor Identifiers negotiation (draft-ietf-tls-trust-anchor-ids) of the TLS connection a request opened,
 * from {@link RequestDiagnostics#trustAnchor()}. Every new TLS connection records one, with or without
 * {@link ClientBuilder#trustAnchorPolicy}; a request that reuses a pooled connection records none. IDs are
 * hexadecimal.
 *
 * @param requestedIds     the IDs the ClientHello requested, in the order sent; a recovery connection requests one
 * @param availableIds     the IDs the server said it can serve, in its order of preference; only a hint unless
 *                         {@code authenticated}
 * @param matchedRequest   the server indicated that its certificate matches one of the requested IDs
 * @param verifiedAnchor   the {@link LkTrustAnchor#identity identity} of the root that verified the server's
 *                         certificate; empty when verification is off or did not succeed
 * @param authenticated    certificate verification and the server's {@code Finished} succeeded on this connection
 * @param echRejected      the server rejected Encrypted Client Hello
 * @param recovered        this is a recovery connection that succeeded, after the attempt in {@code previousAttempt}
 * @param failure          why this connection's handshake failed; empty when it succeeded
 * @param recoveryEligible the failure qualifies for {@link TrustAnchorRecovery#ONCE recovery}
 * @param previousAttempt  the first, failed connection when this one is a recovery connection
 */
public record TrustAnchorInfo(List<String> requestedIds, List<String> availableIds, boolean matchedRequest,
                              Optional<String> verifiedAnchor, boolean authenticated, boolean echRejected,
                              boolean recovered, Optional<String> failure, boolean recoveryEligible,
                              Optional<TrustAnchorInfo> previousAttempt) {

    /** Rejects {@code null} components and keeps immutable copies of the ID lists. */
    public TrustAnchorInfo {
        requestedIds = List.copyOf(requestedIds);
        availableIds = List.copyOf(availableIds);
        Objects.requireNonNull(verifiedAnchor, "verifiedAnchor");
        Objects.requireNonNull(failure, "failure");
        Objects.requireNonNull(previousAttempt, "previousAttempt");
    }

    /** Decodes the {@code trust_anchor} object of the native diagnostics JSON. */
    static TrustAnchorInfo fromJson(JsonNode object) {
        return new TrustAnchorInfo(
                Json.textList(object, "requested_ids"),
                Json.textList(object, "available_ids"),
                Json.bool(object, "matched_request"),
                Json.optText(object, "verified_anchor"),
                Json.bool(object, "authenticated"),
                Json.bool(object, "ech_rejected"),
                Json.bool(object, "recovered"),
                Json.optText(object, "failure"),
                Json.bool(object, "recovery_eligible"),
                Json.optObject(object, "previous_attempt").map(TrustAnchorInfo::fromJson));
    }
}
