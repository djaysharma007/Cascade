package io.github.djaysharma007.cascade.core;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A workflow has a non-blank name of at most 80 characters, exactly one trigger spec,
 * at least one action spec, and at most five distinct tags, and none of its lists can
 * change after construction.
 *
 * <p>Precondition: {@code id}, {@code name} (non-blank, &lt;= 80 chars), {@code trigger}, and
 * a non-empty {@code actions} list are supplied; {@code tags} contains at most 5 distinct
 * non-null tags.
 * <p>Postcondition: all collections are defensively copied and unmodifiable, {@code tags} has
 * no duplicates and size &lt;= 5, and {@code updatedAt} is never null.
 *
 * @param id unique workflow identifier, never null
 * @param name non-blank name of up to 80 characters, never null
 * @param enabled whether workflow is enabled to run
 * @param trigger trigger specification, never null
 * @param conditions optional root condition tree specification
 * @param actions list of action specifications, non-empty and immutable
 * @param tags list of up to 5 distinct tags, immutable and never null
 * @param updatedAt last modification timestamp, never null (defaults to {@link Instant#EPOCH})
 */
public record Workflow(
        WorkflowId id,
        String name,
        boolean enabled,
        PluginSpec trigger,
        ConditionSpec conditions,
        List<PluginSpec> actions,
        List<Tag> tags,
        Instant updatedAt
) {
    public static final int MAX_NAME_LENGTH = 80;
    public static final int MAX_TAGS = 5;

    public Workflow {
        Objects.requireNonNull(id, "Workflow id must not be null");
        Objects.requireNonNull(name, "Workflow name must not be null");
        if (name.isBlank()) {
            throw new IllegalArgumentException("Workflow name must not be blank");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Workflow name must be at most " + MAX_NAME_LENGTH + " characters: " + name);
        }
        Objects.requireNonNull(trigger, "Workflow trigger must not be null");
        Objects.requireNonNull(actions, "Workflow actions must not be null");
        actions = List.copyOf(actions);
        if (actions.isEmpty()) {
            throw new IllegalArgumentException("Workflow must have at least one action spec");
        }
        tags = tags == null ? List.of() : List.copyOf(tags);
        if (tags.size() > MAX_TAGS) {
            throw new IllegalArgumentException("Workflow may have at most " + MAX_TAGS + " tags");
        }
        if (new HashSet<>(tags).size() != tags.size()) {
            throw new IllegalArgumentException("Workflow tags must not contain duplicates");
        }
        updatedAt = updatedAt == null ? Instant.EPOCH : updatedAt;
    }

    /**
     * Convenience constructor defaulting tags to empty and {@code updatedAt} to {@link Instant#EPOCH}.
     */
    public Workflow(
            WorkflowId id,
            String name,
            boolean enabled,
            PluginSpec trigger,
            ConditionSpec conditions,
            List<PluginSpec> actions
    ) {
        this(id, name, enabled, trigger, conditions, actions, List.of(), Instant.EPOCH);
    }

    /**
     * Returns the optional condition tree for this workflow.
     *
     * @return optional condition specification, never null
     */
    public Optional<ConditionSpec> conditionSpec() {
        return Optional.ofNullable(conditions);
    }

    /**
     * Creates a new builder for constructing immutable {@link Workflow} instances.
     *
     * @return new builder instance
     */
    public static WorkflowBuilder builder() {
        return new WorkflowBuilder();
    }
}
