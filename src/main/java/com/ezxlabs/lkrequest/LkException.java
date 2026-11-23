package com.ezxlabs.lkrequest;

import com.ezxlabs.lkrequest.internal.Json;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.Objects;
import java.util.Optional;

/**
 * Unified unchecked exception for lkrequest. Every native call failure is marshalled and thrown as this type.
 *
 * <p>It uses a single base class plus structured fields (error code / phase / retryable / HTTP status),
 * so callers branch on {@link #errorCode()} or {@link #isRetryable()} without having to catch multiple exceptions.
 */
public final class LkException extends RuntimeException {

    private final LkErrorCode errorCode;
    private final int errorCodeValue;
    private final LkPhase phase;
    private final boolean retryable;
    private final int httpStatus;
    private final String diagnosticsJson;
    private final String attemptSummaryJson;

    /**
     * @param message         native-side error message (already copied into a Java string)
     * @param errorCodeValue  raw {@code lk_error_code_t} integer value
     * @param phaseValue      raw {@code lk_phase_t} integer value
     * @param retryable       whether retrying this error is advised
     * @param httpStatus      the associated HTTP status code, or -1 if none
     * @param diagnosticsJson diagnostics JSON, may be {@code null}
     */
    public LkException(String message,
                       int errorCodeValue,
                       int phaseValue,
                       boolean retryable,
                       int httpStatus,
                       String diagnosticsJson) {
        this(message, errorCodeValue, phaseValue, retryable, httpStatus, diagnosticsJson, null);
    }

    /**
     * @param message            native-side error message (already copied into a Java string)
     * @param errorCodeValue     raw {@code lk_error_code_t} integer value
     * @param phaseValue         raw {@code lk_phase_t} integer value
     * @param retryable          whether retrying this error is advised
     * @param httpStatus         the associated HTTP status code, or -1 if none
     * @param diagnosticsJson    diagnostics JSON, may be {@code null}
     * @param attemptSummaryJson attempt summary JSON, may be {@code null}
     */
    public LkException(String message,
                       int errorCodeValue,
                       int phaseValue,
                       boolean retryable,
                       int httpStatus,
                       String diagnosticsJson,
                       String attemptSummaryJson) {
        super(message);
        this.errorCode = LkErrorCode.fromCode(errorCodeValue);
        this.errorCodeValue = errorCodeValue;
        this.phase = LkPhase.fromCode(phaseValue);
        this.retryable = retryable;
        this.httpStatus = httpStatus;
        this.diagnosticsJson = diagnosticsJson;
        this.attemptSummaryJson = attemptSummaryJson;
    }

    /** Error category enum. */
    public LkErrorCode errorCode() {
        return errorCode;
    }

    /** Raw error-code integer value (helps identify new codes not yet covered by the enum). */
    public int errorCodeValue() {
        return errorCodeValue;
    }

    /** The connection phase in which the error occurred. */
    public LkPhase phase() {
        return phase;
    }

    /** Whether retrying this error is advised (e.g. timeouts, closed connections). */
    public boolean isRetryable() {
        return retryable;
    }

    /** The associated HTTP status code; empty when absent. */
    public Optional<Integer> httpStatus() {
        return httpStatus >= 0 ? Optional.of(httpStatus) : Optional.empty();
    }

    /** Diagnostics of the failed request (the timings reached before the error, remote address, ...); empty when native provides none. */
    public Optional<RequestDiagnostics> diagnostics() {
        return Optional.ofNullable(diagnosticsJson).map(RequestDiagnostics::fromJson);
    }

    /** The attempt summary of the failed request; empty unless {@link Request#attemptSummary(boolean)} enabled it. */
    public Optional<AttemptSummary> attemptSummary() {
        return Optional.ofNullable(attemptSummaryJson).map(AttemptSummary::fromJson);
    }

    /**
     * Why {@link ClientBuilder#presetJson} or {@link ClientBuilder#presetFile} rejected a profile bundle; empty for
     * every other error.
     */
    public Optional<PresetError> presetError() {
        return Optional.ofNullable(diagnosticsJson)
                .flatMap(json -> Json.optObject(Json.parseObject(json), "preset_error"))
                .map(PresetError::fromJson);
    }

    @Override
    public String getMessage() {
        return "[" + errorCode + "/" + phase + "] " + super.getMessage();
    }

    /**
     * Why a profile bundle was rejected.
     *
     * @param code    a stable reason: {@code invalid_json}, {@code duplicate_key}, {@code unsupported_version},
     *                {@code legacy_bundle_incomplete}, {@code unknown_field}, {@code invalid_profile},
     *                {@code resource_limit}, {@code feature_unavailable}, {@code unsupported_behavior} or {@code io}
     * @param path    the JSON Pointer of the rejected value, {@code /} when it concerns the whole document
     * @param message what is wrong with it
     */
    public record PresetError(String code, String path, String message) {

        /** Rejects {@code null} for every component. */
        public PresetError {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(message, "message");
        }

        /** Decodes the {@code preset_error} object of the error diagnostics. */
        static PresetError fromJson(JsonNode object) {
            return new PresetError(Json.text(object, "code"), Json.text(object, "path"), Json.text(object, "message"));
        }
    }
}
