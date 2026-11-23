package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Objects;
import java.util.Optional;

/**
 * What one request did to get its answer: how often it was sent, how many connections it started, and why a recovery
 * was refused. Enable it with {@link Request#attemptSummary(boolean)} before sending, then read it from
 * {@link Response#attemptSummary()}, {@link StreamingResponse#attemptSummary()} or {@link LkException#attemptSummary()}.
 * It is separate from {@link RequestDiagnostics} and enables no retry.
 *
 * <p>Counts are submissions the client committed, not ones the server received: a submission that failed or was
 * cancelled still counts. A streaming request stops counting once its headers arrive, so reading its body adds
 * nothing. The summary holds no URL, header, credential or body. It is only read from requests that have finished, so
 * its counts are settled.
 *
 * @param started                       whether the request began executing
 * @param effectiveLimits               the attempt limits in force for the request; empty when they were never
 *                                      resolved, as for an invalid configuration
 * @param httpSubmissions               every HTTP submission: the first, each followed redirect and each resend
 * @param extraHttpSubmissions          the resends, which {@code extraHttpAttemptLimit} caps
 * @param redirects                     the redirects followed
 * @param recoveries                    the recoveries authorized, including ones cancelled before they were sent
 * @param connectInitiations            the TCP and QUIC connections started, including failed starts and the loser of
 *                                      a TCP/QUIC race, which {@code connectAttemptLimit} caps; a reused pooled
 *                                      connection starts none
 * @param probeSuppressedByConnectLimit whether a connection limit kept an optional background probe from starting
 * @param outcome                       how the request ended
 * @param denialReason                  why the last recovery was refused, when that refusal decided the outcome; it
 *                                      does not replace the response or the error
 */
public record AttemptSummary(boolean started, Optional<EffectiveLimits> effectiveLimits, long httpSubmissions,
                             long extraHttpSubmissions, long redirects, long recoveries, long connectInitiations,
                             boolean probeSuppressedByConnectLimit, Outcome outcome,
                             Optional<DenialReason> denialReason) {

    /** Rejects {@code null} for the object components, so absence is always spelled {@link Optional#empty()}. */
    public AttemptSummary {
        Objects.requireNonNull(effectiveLimits, "effectiveLimits");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(denialReason, "denialReason");
    }

    /**
     * The attempt limits in force for a request, each with the level that set it.
     *
     * @param extraHttpAttempts the cap on resends; empty when no level sets one
     * @param extraHttpScope    the level {@code extraHttpAttempts} comes from
     * @param connectAttempts   the cap on connection starts; empty when no level sets one
     * @param connectScope      the level {@code connectAttempts} comes from
     */
    public record EffectiveLimits(Optional<Long> extraHttpAttempts, Optional<AttemptLimit.Scope> extraHttpScope,
                                  Optional<Long> connectAttempts, Optional<AttemptLimit.Scope> connectScope) {

        /** Rejects {@code null} for every component, so absence is always spelled {@link Optional#empty()}. */
        public EffectiveLimits {
            Objects.requireNonNull(extraHttpAttempts, "extraHttpAttempts");
            Objects.requireNonNull(extraHttpScope, "extraHttpScope");
            Objects.requireNonNull(connectAttempts, "connectAttempts");
            Objects.requireNonNull(connectScope, "connectScope");
        }

        /** Decodes the {@code effective_limits} object of a summary. */
        static EffectiveLimits fromJson(JsonNode object) {
            return new EffectiveLimits(
                    Json.optLong(object, "extra_http_attempts"),
                    Json.optText(object, "extra_http_scope").map(AttemptLimit.Scope::fromWire),
                    Json.optLong(object, "connect_attempts"),
                    Json.optText(object, "connect_scope").map(AttemptLimit.Scope::fromWire));
        }
    }

    /** How a request ended. */
    public enum Outcome {
        /** It had not started executing. */
        PENDING("pending"),
        /** It was still executing. */
        ACTIVE("active"),
        /** It returned a response, whatever its status, 4xx and 5xx included. */
        SUCCEEDED("succeeded"),
        /** It failed with an error. */
        FAILED("failed"),
        /** The caller cancelled it. */
        CANCELLED("cancelled"),
        /** An outcome reported by a newer native library that this binding does not know. */
        UNKNOWN(null);

        private final String wire;

        Outcome(String wire) {
            this.wire = wire;
        }

        /** Maps the summary's {@code outcome} name; an unrecognized one maps to {@link #UNKNOWN}. */
        static Outcome fromWire(String wire) {
            for (Outcome outcome : values()) {
                if (wire.equals(outcome.wire)) {
                    return outcome;
                }
            }
            return UNKNOWN;
        }
    }

    /** Why a recovery was refused. */
    public enum DenialReason {
        /** The extra HTTP attempt limit was used up. */
        EXTRA_HTTP_LIMIT("extra_http_limit"),
        /** The connect attempt limit was used up. */
        CONNECT_LIMIT("connect_limit"),
        /** The request had already been sent and was not safe to send again. */
        REPLAY_DENIED("replay_denied"),
        /** The request body could not be sent a second time. */
        BODY_UNAVAILABLE("body_unavailable"),
        /** The protocol-level recovery, such as an HTTP version fallback, had already been used. */
        PROTOCOL_OWNER_EXHAUSTED("protocol_owner_exhausted"),
        /** The request was cancelled. */
        CANCELLED("cancelled"),
        /** The request's deadline had passed. */
        DEADLINE("deadline"),
        /** The recovery lacked the request state it needed. */
        MISSING_CONTEXT("missing_context"),
        /** The attempt limits could not be resolved. */
        INVALID_CONFIGURATION("invalid_configuration"),
        /** An attempt counter reached its maximum. */
        COUNTER_EXHAUSTED("counter_exhausted"),
        /** A reason reported by a newer native library that this binding does not know. */
        UNKNOWN(null);

        private final String wire;

        DenialReason(String wire) {
            this.wire = wire;
        }

        /** Maps the summary's {@code denial_reason} name; an unrecognized one maps to {@link #UNKNOWN}. */
        static DenialReason fromWire(String wire) {
            for (DenialReason reason : values()) {
                if (wire.equals(reason.wire)) {
                    return reason;
                }
            }
            return UNKNOWN;
        }
    }

    /** Decodes the summary JSON native copies out of a response, stream or error. */
    static AttemptSummary fromJson(String json) {
        JsonNode object = Json.parseObject(json);
        return new AttemptSummary(
                Json.bool(object, "started"),
                Json.optObject(object, "effective_limits").map(EffectiveLimits::fromJson),
                Json.integer(object, "http_submissions"),
                Json.integer(object, "extra_http_submissions"),
                Json.integer(object, "redirects"),
                Json.integer(object, "recoveries"),
                Json.integer(object, "connect_initiations"),
                Json.bool(object, "probe_suppressed_by_connect_limit"),
                Outcome.fromWire(Json.text(object, "outcome")),
                Json.optText(object, "denial_reason").map(DenialReason::fromWire));
    }
}
