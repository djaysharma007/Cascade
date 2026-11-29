package io.github.djaysharma007.cascade.core;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies {@link Workflow} invariants including tag limits and all five ways a guarantee can leak.
 */
class WorkflowInvariantTest {

    @Test
    void validWorkflowWithTagsBuildsSuccessfully() {
        PluginSpec trigger = PluginSpec.of("timer", null);
        PluginSpec action = PluginSpec.of("print-message", null);
        Instant now = Instant.parse("2026-11-29T10:15:30Z");

        Workflow workflow = Workflow.builder()
                .id(WorkflowId.random())
                .name("Test Workflow")
                .enabled(true)
                .trigger(trigger)
                .addAction(action)
                .addTag(Tag.of("Daily"))
                .addTag(Tag.of("utilities"))
                .updatedAt(now)
                .build();

        assertThat(workflow.name()).isEqualTo("Test Workflow");
        assertThat(workflow.enabled()).isTrue();
        assertThat(workflow.actions()).hasSize(1);
        assertThat(workflow.tags()).containsExactly(Tag.of("daily"), Tag.of("utilities"));
        assertThat(workflow.updatedAt()).isEqualTo(now);
    }

    @Test
    void leak1_noPublicSettersOrMutableFields() {
        for (Method method : Workflow.class.getMethods()) {
            assertThat(method.getName()).doesNotStartWith("set");
        }
        for (Field field : Workflow.class.getDeclaredFields()) {
            assertThat(Modifier.isFinal(field.getModifiers())).isTrue();
        }
    }

    @Test
    void leak2_collectionsAndBuilderListsAreDefensivelyCopied() {
        PluginSpec trigger = PluginSpec.of("timer", null);
        PluginSpec action1 = PluginSpec.of("print-message", null);

        List<PluginSpec> actionList = new ArrayList<>();
        actionList.add(action1);
        List<Tag> tagList = new ArrayList<>();
        tagList.add(Tag.of("work"));

        WorkflowBuilder builder = Workflow.builder()
                .name("Test")
                .trigger(trigger)
                .actions(actionList)
                .tags(tagList);

        // Mutating caller lists even before build() must not affect builder or built workflow
        actionList.add(PluginSpec.of("move-file", null));
        tagList.add(Tag.of("mutated"));

        Workflow workflow = builder.build();
        assertThat(workflow.actions()).hasSize(1);
        assertThat(workflow.tags()).containsExactly(Tag.of("work"));

        // Mutating returned lists throws UnsupportedOperationException
        assertThatThrownBy(() -> workflow.actions().add(action1))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> workflow.tags().add(Tag.of("extra")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void leak3_collectionElementsAreImmutable() {
        Workflow workflow = Workflow.builder()
                .name("Immutable Elements")
                .trigger(PluginSpec.of("manual", null))
                .addAction(PluginSpec.of("print-message", Map.of("text", "hi")))
                .addTag(Tag.of("finance"))
                .build();

        for (Tag tag : workflow.tags()) {
            assertThat(tag.getClass().isRecord()).isTrue();
        }
        for (PluginSpec action : workflow.actions()) {
            assertThatThrownBy(() -> action.params().put("hacked", true))
                    .isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @Test
    void leak4_constructorRejectsInvalidNamesTriggerActionsAndTags() {
        PluginSpec trigger = PluginSpec.of("timer", null);
        PluginSpec action = PluginSpec.of("print-message", null);

        assertThatThrownBy(() -> Workflow.builder()
                .name("   ")
                .trigger(trigger)
                .addAction(action)
                .build())
                .isInstanceOf(IllegalArgumentException.class);

        String longName = "A".repeat(81);
        assertThatThrownBy(() -> Workflow.builder()
                .name(longName)
                .trigger(trigger)
                .addAction(action)
                .build())
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> Workflow.builder()
                .name("Test")
                .addAction(action)
                .build())
                .isInstanceOf(NullPointerException.class);

        assertThatThrownBy(() -> Workflow.builder()
                .name("Test")
                .trigger(trigger)
                .build())
                .isInstanceOf(IllegalArgumentException.class);

        // Reject duplicate tags even if differing in casing/whitespace before normalization
        assertThatThrownBy(() -> new Workflow(
                WorkflowId.random(),
                "Dup Tags",
                true,
                trigger,
                null,
                List.of(action),
                List.of(Tag.of("PDF"), Tag.of("pdf")),
                Instant.EPOCH
        )).isInstanceOf(IllegalArgumentException.class);

        // Reject more than 5 tags
        assertThatThrownBy(() -> new Workflow(
                WorkflowId.random(),
                "Too Many Tags",
                true,
                trigger,
                null,
                List.of(action),
                List.of(Tag.of("t1"), Tag.of("t2"), Tag.of("t3"), Tag.of("t4"), Tag.of("t5"), Tag.of("t6")),
                Instant.EPOCH
        )).isInstanceOf(IllegalArgumentException.class);

        // Reject null elements inside tags list
        assertThatThrownBy(() -> new Workflow(
                WorkflowId.random(),
                "Null Tag Element",
                true,
                trigger,
                null,
                List.of(action),
                Arrays.asList(Tag.of("t1"), null),
                Instant.EPOCH
        )).isInstanceOf(NullPointerException.class);
    }

    @Test
    void leak5_equalityAndHashCodeIncludeTagsAndUpdatedAt() {
        WorkflowId id = WorkflowId.random();
        PluginSpec trigger = PluginSpec.of("manual", Map.of());
        PluginSpec action = PluginSpec.of("print-message", Map.of("text", "ok"));
        Instant ts = Instant.parse("2026-11-29T12:00:00Z");

        Workflow wf1 = Workflow.builder()
                .id(id).name("Same").enabled(true).trigger(trigger).addAction(action)
                .addTag(Tag.of("Work")).updatedAt(ts).build();
        Workflow wf2 = Workflow.builder()
                .id(id).name("Same").enabled(true).trigger(trigger).addAction(action)
                .addTag(Tag.of("work")).updatedAt(ts).build();
        Workflow wfDifferentTag = Workflow.builder()
                .id(id).name("Same").enabled(true).trigger(trigger).addAction(action)
                .addTag(Tag.of("personal")).updatedAt(ts).build();

        assertThat(wf1).isEqualTo(wf2);
        assertThat(wf1.hashCode()).isEqualTo(wf2.hashCode());
        assertThat(wf1).isNotEqualTo(wfDifferentTag);

        Map<Workflow, String> map = new HashMap<>();
        map.put(wf1, "entry");
        assertThat(map.get(wf2)).isEqualTo("entry");
    }
}
