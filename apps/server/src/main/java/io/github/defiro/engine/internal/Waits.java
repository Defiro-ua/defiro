package io.github.defiro.engine.internal;

import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Who is changing a step whose decision was undone (Pedro, 2026-11-29). Undoing never waits for the
 * people after it, even if one of them took the next task: that task is withdrawn, and they wait
 * until the step is decided again, which the workflow then takes on afresh. Meanwhile, whoever acts
 * on what came after it is told «Aguarde um momento, Rui Matos, Chefe de Divisão, está a alterar o
 * passo anterior.»: a candidate of the withdrawn task, or the requester of an undone return.
 */
@Component
class Waits {

    private final AuditLog auditLog;
    private final Tasks tasks;

    Waits(AuditLog auditLog, Tasks tasks) {
        this.auditLog = auditLog;
        this.tasks = tasks;
    }

    /** Who is changing the step before this task, which they withdrew, if the person is its candidate. */
    Optional<String> before(Tasks.Task task, UUID person) {
        return undoing(task.procedure())
                .filter(undone -> task.id().toString().equals(undone.details().get(Decisions.WITHDREW)))
                .filter(undone -> tasks.isCandidate(task.id(), person))
                .map(AuditLog.Entry::who);
    }

    /** Who is changing the step before the one this person was a candidate of, in this procedure. */
    Optional<String> before(UUID procedure, UUID person) {
        return undoing(procedure)
                .filter(undone -> undone.details().get(Decisions.WITHDREW) instanceof String withdrawn
                        && tasks.isCandidate(UUID.fromString(withdrawn), person))
                .map(AuditLog.Entry::who);
    }

    /**
     * Who is changing the return they undid, while the requester would resubmit the request. For
     * UC20 (Dinis): the resubmission asks this first, and refuses with WaitException.
     */
    Optional<String> forRequester(UUID procedure) {
        return undoing(procedure)
                .filter(undone ->
                        Outcome.RETURNED.code().equals(undone.details().get(Decisions.DECISION)))
                .map(AuditLog.Entry::who);
    }

    // The procedure's newest undoing, while the step it opened again is still undecided
    private Optional<AuditLog.Entry> undoing(UUID procedure) {
        return auditLog.latest(procedure, Decisions.UNDONE)
                .filter(undone ->
                        tasks.find(undone.task()).map(Tasks.Task::isOpen).orElse(false));
    }
}
