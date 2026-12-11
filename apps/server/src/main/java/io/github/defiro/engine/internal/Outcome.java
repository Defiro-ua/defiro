package io.github.defiro.engine.internal;

import io.github.defiro.spec.StepSpecification;
import java.util.List;
import java.util.function.Function;

/**
 * What a reviewer may decide at a step, and what each decision asks of them. Where it takes the
 * request is the workflow's (Workflows), not the outcome's. A new outcome is one more line here.
 */
enum Outcome {
    APPROVED("approved", Procedures.CLOSED, null, Message.OPTIONAL),
    /** The notes left on the fields may say what to correct, instead of the message. */
    RETURNED("returned", Procedures.CLOSED, StepSpecification::returnReasons, Message.UNLESS_NOTES),
    /** The notes do not go with it, so it always needs the message (Pedro, 2026-11-23). */
    REJECTED("rejected", Procedures.REJECTED, StepSpecification::rejectReasons, Message.ALWAYS);

    private enum Message {
        OPTIONAL,
        UNLESS_NOTES,
        ALWAYS
    }

    private final String code;
    private final String endsAs;
    private final Function<StepSpecification, List<String>> reasons;
    private final Message message;

    Outcome(String code, String endsAs, Function<StepSpecification, List<String>> reasons, Message message) {
        this.code = code;
        this.endsAs = endsAs;
        this.reasons = reasons;
        this.message = message;
    }

    /** Its name in the workflow's transitions, in the task and in the audit log. */
    String code() {
        return code;
    }

    /** The status of a procedure this outcome ends. */
    String endsAs() {
        return endsAs;
    }

    /** Whether the reviewer chooses reasons, from those the step has. */
    boolean hasReasons() {
        return reasons != null;
    }

    List<String> reasonsAt(StepSpecification step) {
        return hasReasons() ? reasons.apply(step) : List.of();
    }

    boolean needsMessage(int notes) {
        return message == Message.ALWAYS || (message == Message.UNLESS_NOTES && notes == 0);
    }
}
