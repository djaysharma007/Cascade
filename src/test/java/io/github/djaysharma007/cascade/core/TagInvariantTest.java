package io.github.djaysharma007.cascade.core;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies {@link Tag} invariants and tests against all five ways an invariant guarantee can leak.
 */
class TagInvariantTest {

    @Test
    void normalizesValidTagInputs() {
        Tag simple = Tag.of("Finance");
        Tag padded = Tag.of("  Work Documents-2026  ");
        Tag maxLen = Tag.of("a".repeat(Tag.MAX_LENGTH));

        assertThat(simple.value()).isEqualTo("finance");
        assertThat(padded.value()).isEqualTo("work documents-2026");
        assertThat(maxLen.value()).hasSize(Tag.MAX_LENGTH);
    }

    @Test
    void leak1_noPublicSettersOrMutableFields() {
        for (Method method : Tag.class.getMethods()) {
            assertThat(method.getName()).doesNotStartWith("set");
        }
        for (Field field : Tag.class.getDeclaredFields()) {
            assertThat(Modifier.isFinal(field.getModifiers())).isTrue();
        }
    }

    @Test
    void leak2_noEscapingReference() {
        String input = "reports-2026";
        Tag tag = new Tag(input);
        assertThat(tag.value()).isEqualTo("reports-2026");
        assertThat(tag.value()).isInstanceOf(String.class);
    }

    @Test
    void leak3_noMutableInnerState() {
        Tag tag = Tag.of("archive");
        assertThat(tag.getClass().isRecord()).isTrue();
        for (var component : tag.getClass().getRecordComponents()) {
            assertThat(component.getType()).isEqualTo(String.class);
        }
    }

    @Test
    void leak4_constructorRejectsInvalidInputs() {
        assertThatThrownBy(() -> new Tag(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Tag("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Tag("    ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Tag("a".repeat(25))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Tag("bad_underscore")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Tag("bad,comma")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Tag("bad!symbol")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Tag("line\nbreak")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void leak5_equalityAndHashCodeContract() {
        Tag t1 = Tag.of("Finance");
        Tag t2 = new Tag("  finance ");
        Tag t3 = Tag.of("receipts");

        assertThat(t1).isEqualTo(t2);
        assertThat(t2).isEqualTo(t1);
        assertThat(t1.hashCode()).isEqualTo(t2.hashCode());
        assertThat(t1).isNotEqualTo(t3);
        assertThat(t1.compareTo(t3)).isLessThan(0);

        Map<Tag, String> map = new HashMap<>();
        map.put(t1, "matching");
        assertThat(map.get(t2)).isEqualTo("matching");
    }
}
