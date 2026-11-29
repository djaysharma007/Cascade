package io.github.djaysharma007.cascade.storage;

import io.github.djaysharma007.cascade.core.ConditionSpec;
import io.github.djaysharma007.cascade.core.PluginSpec;
import io.github.djaysharma007.cascade.core.Tag;
import io.github.djaysharma007.cascade.core.Workflow;
import io.github.djaysharma007.cascade.core.WorkflowId;
import io.github.djaysharma007.cascade.core.WorkflowRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class JsonWorkflowRepositoryTest {

    @TempDir
    Path tempDir;

    private JsonWorkflowRepository repository;

    @BeforeEach
    void setUp() {
        repository = new JsonWorkflowRepository(tempDir);
    }

    @Test
    void roundTripSaveAndFindByIdWithTagsAndUpdatedAt() {
        Instant editedAt = Instant.parse("2026-11-29T08:30:00Z");
        Workflow wf = Workflow.builder()
                .name("Sort assignments")
                .enabled(true)
                .trigger(PluginSpec.of("file-created", Map.of("folder", "C:/Downloads")))
                .conditions(ConditionSpec.allOf(List.of(
                        ConditionSpec.leaf("extension-is", Map.of("value", ".pdf")),
                        ConditionSpec.leaf("name-contains", Map.of("text", "assignment"))
                )))
                .addAction(PluginSpec.of("move-file", Map.of("destinationFolder", "C:/Assignments")))
                .addAction(PluginSpec.of("print-message", Map.of("text", "Saved {fileName}")))
                .addTag(Tag.of("College"))
                .addTag(Tag.of("pdf sorting"))
                .updatedAt(editedAt)
                .build();

        repository.save(wf);

        Optional<Workflow> loaded = repository.findById(wf.id());
        assertThat(loaded).isPresent();
        Workflow restored = loaded.get();
        assertThat(restored.id()).isEqualTo(wf.id());
        assertThat(restored.name()).isEqualTo("Sort assignments");
        assertThat(restored.enabled()).isTrue();
        assertThat(restored.trigger().pluginId().value()).isEqualTo("file-created");
        assertThat(restored.conditionSpec()).isPresent();
        assertThat(restored.conditionSpec().get().children()).hasSize(2);
        assertThat(restored.actions()).hasSize(2);
        assertThat(restored.tags()).containsExactly(Tag.of("college"), Tag.of("pdf sorting"));
        assertThat(restored.updatedAt()).isEqualTo(editedAt);

        Path filePath = tempDir.resolve(wf.id().value().toString() + ".json");
        assertThat(filePath).exists();
        try {
            String json = Files.readString(filePath);
            assertThat(json).contains("\"schemaVersion\" : 1");
            assertThat(json).contains("\"Sort assignments\"");
            assertThat(json).contains("\"college\"");
            assertThat(json).contains("\"pdf sorting\"");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void loadsStoredV12FileWithoutTagsOrUpdatedAt() throws IOException {
        Path legacyFile = tempDir.resolve("3f2a9c1e-5b7d-4e8a-9c21-7d4e5f6a8b90.json");
        try (InputStream is = getClass().getResourceAsStream("/v1_2_workflow.json")) {
            assertThat(is).isNotNull();
            Files.copy(is, legacyFile);
        }

        Optional<Workflow> loaded = repository.findById(WorkflowId.of("3f2a9c1e-5b7d-4e8a-9c21-7d4e5f6a8b90"));
        assertThat(loaded).isPresent();
        Workflow wf = loaded.get();
        assertThat(wf.name()).isEqualTo("Stored v1.2 Sort Assignments");
        assertThat(wf.tags()).isEmpty();
        assertThat(wf.updatedAt()).isNotNull();
        assertThat(repository.findAll()).hasSize(1);
        assertThat(repository.getCorruptFiles()).isEmpty();
    }

    @Test
    void findAllAndDeletion() {
        Workflow wf1 = Workflow.builder()
                .name("Workflow 1")
                .trigger(PluginSpec.of("manual", Map.of()))
                .addAction(PluginSpec.of("print-message", Map.of("text", "1")))
                .build();

        Workflow wf2 = Workflow.builder()
                .name("Workflow 2")
                .trigger(PluginSpec.of("manual", Map.of()))
                .addAction(PluginSpec.of("print-message", Map.of("text", "2")))
                .build();

        repository.save(wf1);
        repository.save(wf2);

        List<Workflow> all = repository.findAll();
        assertThat(all).hasSize(2);

        repository.delete(wf1.id());
        assertThat(repository.findById(wf1.id())).isEmpty();
        assertThat(repository.findAll()).hasSize(1);
    }

    @Test
    void corruptFileAndInvalidTagsAreHandledGracefullyWithoutCrashing() throws IOException {
        Path corruptFile = tempDir.resolve("corrupt-workflow.json");
        Files.writeString(corruptFile, "{ this is not valid json !!!");

        Path invalidTagsFile = tempDir.resolve("3f2a9c1e-5b7d-4e8a-9c21-7d4e5f6a8b91.json");
        Files.writeString(invalidTagsFile, """
                {
                  "schemaVersion": 1,
                  "id": "3f2a9c1e-5b7d-4e8a-9c21-7d4e5f6a8b91",
                  "name": "Too Many Tags",
                  "enabled": true,
                  "trigger": { "type": "manual", "params": {} },
                  "actions": [{ "type": "print-message", "params": { "text": "x" } }],
                  "tags": ["a", "b", "c", "d", "e", "f"]
                }
                """);

        List<Workflow> workflows = repository.findAll();
        assertThat(workflows).isEmpty();

        List<WorkflowRepository.CorruptWorkflowFile> corrupt = repository.getCorruptFiles();
        assertThat(corrupt).hasSize(2);
    }
}
