package io.github.djaysharma007.cascade.core;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A tag is a trimmed, lowercase label of 1 to 24 characters containing only
 * letters, digits, spaces, and hyphens.
 *
 * <p>Precondition: {@code value} must not be null, and after trimming must contain
 * 1 to 24 characters consisting solely of letters, digits, spaces, and hyphens.
 * <p>Postcondition: {@link #value()} is always trimmed, lowercase, 1 to 24 characters
 * long, and free of punctuation, symbols, underscores, or control characters.
 *
 * @param value normalized tag text, never null
 */
public record Tag(String value) implements Comparable<Tag> {

    public static final int MAX_LENGTH = 24;
    private static final Pattern VALID_PATTERN = Pattern.compile("^[\\p{L}\\p{N} -]{1,24}$");

    public Tag {
        Objects.requireNonNull(value, "Tag value must not be null");
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Tag must not be blank");
        }
        if (normalized.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Tag must be at most " + MAX_LENGTH + " characters: " + normalized);
        }
        if (!VALID_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException(
                    "Tag may contain only letters, digits, spaces, and hyphens: " + value);
        }
        value = normalized;
    }

    /**
     * Parses and validates a tag from raw user or serialized input.
     *
     * @param raw tag text to normalize and validate, never null
     * @return validated immutable {@link Tag}
     */
    public static Tag of(String raw) {
        return new Tag(raw);
    }

    @Override
    public int compareTo(Tag other) {
        Objects.requireNonNull(other, "other Tag must not be null");
        return this.value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
