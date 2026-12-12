package io.github.defiro.spec;

import java.util.List;

/**
 * A workflow as the Workflow Designer publishes it and the Workflow Engine runs it. The Engine
 * keeps each one as an immutable version.
 *
 * @param schemaVersion the version of this format
 * @param code the start of the references of its requests, such as AC in AC-2026-0147 (#95)
 * @param steps the path, starting with the request
 */
public record WorkflowSpecification(
        int schemaVersion, String name, String code, List<StepSpecification> steps, List<Transition> transitions) {

    public static final int SCHEMA_VERSION = 1;

    public WorkflowSpecification {
        steps = List.copyOf(steps);
        transitions = List.copyOf(transitions);
    }

    /** A workflow with no code of its own */
    public WorkflowSpecification(
            int schemaVersion, String name, List<StepSpecification> steps, List<Transition> transitions) {
        this(schemaVersion, name, null, steps, transitions);
    }
}
