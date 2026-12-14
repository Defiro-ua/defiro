package io.github.defiro.engine.internal;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The request as its requester follows it (UC25): its state, and when it changed, instead of the
 * review's steps and history. Approving a step, taking or releasing a task, a failed attempt or a
 * view do not change the state, so they are not there. A decision that was undone is not there
 * either: for the requester, the state did not change.
 */
final class StateChanges {

    // The entries that may change the state, and the decisions an undoing takes back
    private static final Set<String> CHANGES = Set.of(
            NewRequests.SUBMITTED,
            Outcome.APPROVED.code(),
            Outcome.RETURNED.code(),
            Outcome.REJECTED.code(),
            History.RESUBMITTED,
            History.CLOSED);

    private StateChanges() {}

    /** A change of the request's state, as its requester reads it. */
    record StateChange(OffsetDateTime at, String text) {}

    /** The changes of the request's state, the oldest first, from the procedure's entries. */
    static List<StateChange> of(List<AuditLog.Entry> entries) {
        List<AuditLog.Entry> kept = new ArrayList<>();
        for (AuditLog.Entry entry : entries) {
            if (CHANGES.contains(entry.action())) {
                kept.add(entry);
            } else if (Decisions.UNDONE.equals(entry.action())) {
                takeBack(kept, entry);
            }
        }
        return kept.stream()
                .map(entry -> {
                    String text = text(entry);
                    return text == null ? null : new StateChange(entry.at(), text);
                })
                .filter(Objects::nonNull)
                .toList();
    }

    /** The state of a procedure, as its requester reads it. */
    static String state(String procedureState) {
        return switch (procedureState) {
            case Procedures.RETURNED -> "Devolvido para correção";
            case Procedures.REJECTED -> "Rejeitado";
            case Procedures.CLOSED -> "Fechado";
            default -> "Em análise";
        };
    }

    // The undoing names the decision it took back, whichever it was (approved, returned or rejected),
    // and the task it was made on: the newest such decision goes. An entry from before UC18 has no
    // decision: only approvals could be undone
    private static void takeBack(List<AuditLog.Entry> kept, AuditLog.Entry undone) {
        Object decision = Objects.requireNonNullElse(undone.details().get(Decisions.DECISION), Outcome.APPROVED.code());
        for (int k = kept.size() - 1; k >= 0; k--) {
            AuditLog.Entry entry = kept.get(k);
            if (entry.action().equals(decision) && Objects.equals(entry.task(), undone.task())) {
                kept.remove(k);
                return;
            }
        }
    }

    // A decision changes the state only when it takes the request out of review: one that goes on to
    // a step to be reviewed («Passou ao passo …») names that step, and leaves the state as it was
    private static String text(AuditLog.Entry entry) {
        boolean goesOn = entry.details().get(Decisions.NEXT_STEP) != null;
        return switch (entry.action()) {
            case NewRequests.SUBMITTED -> "Submetido";
            case History.RESUBMITTED -> "Reenviado (versão " + entry.details().get("version") + ")";
            case History.CLOSED -> "Fechado";
            // UC22 (Bernardo): until the final validation writes «closed», approving the last step
            // ends the procedure, and that approval is its closing
            case "approved" -> goesOn ? null : "Fechado";
            case "returned" -> goesOn ? null : "Devolvido para correção";
            case "rejected" -> goesOn ? null : "Rejeitado";
            default -> null;
        };
    }
}
