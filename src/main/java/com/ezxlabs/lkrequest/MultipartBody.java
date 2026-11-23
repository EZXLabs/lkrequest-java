package com.ezxlabs.lkrequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable description of a {@code multipart/form-data} request body: an ordered collection of
 * text fields and file parts.
 *
 * <p>Build one with {@link #builder()} and pass it to {@link Request#multipart(MultipartBody)}.
 * This class holds no native resources; it is a pure-Java description, and the actual marshalling
 * happens all at once inside the {@code multipart(...)} call.
 */
public final class MultipartBody {

    /** A single multipart part: a {@link TextPart text field} or a {@link FilePart file}. */
    public sealed interface Part permits TextPart, FilePart {
    }

    /** A text field. */
    public record TextPart(String name, String value) implements Part {
        public TextPart {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(value, "value");
        }
    }

    /** A file part; pass an empty string for {@code contentType} to leave it unspecified (native picks the default). */
    public record FilePart(String name, String filename, String contentType, byte[] data) implements Part {
        public FilePart {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(filename, "filename");
            Objects.requireNonNull(contentType, "contentType");
            Objects.requireNonNull(data, "data");
        }
    }

    private final List<Part> parts;

    private MultipartBody(List<Part> parts) {
        this.parts = parts;
    }

    /** Creates a builder. */
    public static Builder builder() {
        return new Builder();
    }

    /** Package-private access: the read-only list of parts. */
    List<Part> parts() {
        return parts;
    }

    /** Builder for {@link MultipartBody}: chain part appends, then call {@link #build()}. */
    public static final class Builder {

        private final List<Part> parts = new ArrayList<>();

        /** Appends a text field. */
        public Builder text(String name, String value) {
            parts.add(new TextPart(name, value));
            return this;
        }

        /** Appends a file part; pass an empty string for {@code contentType} to let native pick the default. */
        public Builder file(String name, String filename, String contentType, byte[] data) {
            parts.add(new FilePart(name, filename, contentType, data));
            return this;
        }

        /** Builds the immutable {@link MultipartBody}. */
        public MultipartBody build() {
            return new MultipartBody(List.copyOf(parts));
        }
    }
}
