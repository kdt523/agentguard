package io.agentguard.core.drift;

import java.util.List;
import java.util.Objects;

/**
 * Field-level change of one tool between its approved and current definition. {@code description}
 * is a word diff; {@code schema} and {@code annotations} are JSON Pointer changes.
 */
public record ToolDiff(
    String toolName,
    String oldSha256,
    String newSha256,
    List<WordDiff.Edit> description,
    List<JsonDiff.Change> schema,
    List<JsonDiff.Change> annotations) {

  public ToolDiff {
    Objects.requireNonNull(toolName, "toolName");
    description = description == null ? List.of() : List.copyOf(description);
    schema = schema == null ? List.of() : List.copyOf(schema);
    annotations = annotations == null ? List.of() : List.copyOf(annotations);
  }

  /** True when the description text changed (not only whitespace-equal runs). */
  public boolean descriptionChanged() {
    return description.stream().anyMatch(e -> e.op() != WordDiff.Op.EQUAL);
  }
}
