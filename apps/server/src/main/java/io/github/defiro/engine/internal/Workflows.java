package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.Procedures.Procedure;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.Transition;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The workflow a procedure runs, in its own version: its steps, and where each outcome of a step
 * takes the request. Nothing else in the Engine decides where a request goes.
 */
@Component
class Workflows {

    /** Where an outcome takes the request. */
    sealed interface Destination {}

    /** A step for its candidates to review. */
    record Review(StepSpecification step) implements Destination {}

    /** Back to the requester, at the request's step, to be corrected. */
    record Requester(StepSpecification step) implements Destination {}

    /** The procedure ends. */
    record End() implements Destination {}

    /** The procedure's own copy of the specification it started on. */
    WorkflowSpecification of(Procedure procedure) {
        return procedure.specification();
    }

    /** The step of the request: the first of the path. */
    static StepSpecification request(WorkflowSpecification specification) {
        return specification.steps().getFirst();
    }

    static StepSpecification step(WorkflowSpecification specification, String id) {
        return specification.steps().stream()
                .filter(step -> step.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No step " + id + " in " + specification.name()));
    }

    /** Where this outcome of the step takes the request, or empty if the workflow has no such transition. */
    static Optional<Destination> destination(WorkflowSpecification specification, String step, String outcome) {
        return specification.transitions().stream()
                .filter(transition ->
                        transition.from().equals(step) && transition.outcome().equals(outcome))
                .findFirst()
                .map(transition -> destination(specification, transition));
    }

    private static Destination destination(WorkflowSpecification specification, Transition transition) {
        if (transition.to() == null) {
            return new End();
        }
        StepSpecification to = step(specification, transition.to());
        // The path starts with the request
        return to.id().equals(request(specification).id()) ? new Requester(to) : new Review(to);
    }
}
