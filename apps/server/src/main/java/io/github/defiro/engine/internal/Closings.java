package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.Procedures.Procedure;
import io.github.defiro.engine.internal.Tasks.Task;
import io.github.defiro.engine.internal.Workflows.End;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * «Validar e fechar» (UC22): whoever took the final validation closes the procedure, and its
 * reimbursement order is generated. All or nothing: the order is rendered and stored with no
 * transaction open, and one short transaction then decides the task, records the document, closes
 * the procedure and writes the history. Until it commits nothing has changed; if it fails or loses,
 * the stored bytes are a leftover that {@link GeneratedDocuments#sweep} deletes.
 *
 * <p>The task's row is what a closing and an undoing of the step before contend for: both change it
 * with one conditional statement (Tasks), so exactly one of them wins.
 */
@Component
class Closings {

    static final String FINAL_VALIDATION = "final-validation";
    static final String CLOSED = "closed";
    static final String GENERATED = "generated";
    static final String DATES_ACCEPTED = "datesAccepted";
    static final String DOCUMENT = "document";
    static final String PDF = "application/pdf";

    private static final Logger log = LoggerFactory.getLogger(Closings.class);

    private final Tasks tasks;
    private final Procedures procedures;
    private final Workflows workflows;
    private final Decisions decisions;
    private final Notes notes;
    private final AuditLog auditLog;
    private final GeneratedDocuments documents;
    private final OrderRenderer renderer;
    private final StepAnswers stepAnswers;
    private final Clock clock;
    private final TransactionTemplate transaction;

    Closings(
            Tasks tasks,
            Procedures procedures,
            Workflows workflows,
            Decisions decisions,
            Notes notes,
            AuditLog auditLog,
            GeneratedDocuments documents,
            OrderRenderer renderer,
            StepAnswers stepAnswers,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.tasks = tasks;
        this.procedures = procedures;
        this.workflows = workflows;
        this.decisions = decisions;
        this.notes = notes;
        this.auditLog = auditLog;
        this.documents = documents;
        this.renderer = renderer;
        this.stepAnswers = stepAnswers;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactions);
    }

    /** The closed request, its final document, and the requester who can now download it. */
    record Closed(UUID task, String reference, String filename, String requesterName, String requesterJobTitle) {}

    /**
     * Closes the procedure of the final-validation task, or gives empty if there is no such task.
     * Closing it again, as the same person, gives the same as the first time and changes nothing.
     * Not transactional: the order renders with no connection held.
     *
     * @param datesAccepted whether the person accepts the certificate's dates as they are, which
     *     closing needs only when they do not match the trip
     * @throws DatesNotAcceptedException if the dates do not match and were not accepted
     * @throws ClosingFailedException if the order could not be generated, stored or recorded
     */
    Optional<Closed> close(UUID id, boolean datesAccepted, Person person) {
        return tasks.find(id).map(task -> close(task, datesAccepted, person));
    }

    private Closed close(Task task, boolean datesAccepted, Person person) {
        // 1. Check, without writing
        Procedure procedure = procedures.find(task.procedure()).orElseThrow();
        WorkflowSpecification specification = workflows.of(procedure);
        UUID me = person.id();
        if (!tasks.isCandidate(task.id(), me)) {
            throw new NotAllowedException();
        }
        StepSpecification step = Workflows.step(specification, task.step());
        mustBeFinalValidation(specification, step);
        if (!task.isOpen()) {
            return lateComer(task, procedure, person);
        }
        if (!me.equals(task.takenBy())) {
            throw new NotAllowedException();
        }
        RequestData request = procedures.request(procedure.id());
        boolean datesConflict = FinalChecks.datesConflict(FinalChecks.of(request.answers()));
        if (datesConflict && !datesAccepted) {
            throw new DatesNotAcceptedException();
        }

        Optional<Closed> closed;
        try {
            // 2. Render, with no transaction open: one instant for the whole closing
            OffsetDateTime now = OffsetDateTime.now(clock);
            String filename = ReimbursementOrder.filename(procedure.reference());
            byte[] pdf = renderer.render(ReimbursementOrder.of(
                    specification.name(),
                    procedure.reference(),
                    request,
                    toReimburse(procedure.id(), specification),
                    new ReimbursementOrder.Closer(person.name(), person.jobTitle()),
                    now));
            // 3. Reserve a key, then store the bytes there: nothing points at them yet
            String key = documents.reserve();
            documents.put(key, pdf);
            String sha256 = Files.sha256(pdf);
            // 4. One transaction closes it, or nothing changes
            closed = transaction.execute(status -> {
                if (!tasks.decide(task.id(), Outcome.APPROVED.code(), me)) {
                    status.setRollbackOnly();
                    return Optional.empty();
                }
                // While the task is open nothing else changes the request: belt and braces
                int newest = procedures.request(procedure.id()).version();
                if (newest != request.version()) {
                    throw new IllegalStateException("The order of " + procedure.reference() + " is of version "
                            + request.version() + ", and the request is at version " + newest);
                }
                int sent = notes.send(task.id());
                documents.record(procedure.id(), filename, PDF, key, sha256, now);
                procedures.close(procedure.id(), now);
                Map<String, Object> closing = Decisions.at(step, person);
                closing.put(Decisions.SENT_NOTES, sent);
                // Only dates that did not match were accepted as they are
                closing.put(DATES_ACCEPTED, datesConflict);
                closing.put(DOCUMENT, filename);
                auditLog.append(me, AuditLog.REVIEWER, procedure.id(), CLOSED, task.id(), closing, now);
                Map<String, Object> generated = new LinkedHashMap<>();
                generated.put("name", person.name());
                generated.put("jobTitle", person.jobTitle());
                generated.put(DOCUMENT, filename);
                auditLog.append(me, AuditLog.REVIEWER, procedure.id(), GENERATED, task.id(), generated, now);
                return Optional.of(closed(task, procedure, filename, request.requester()));
            });
        } catch (RuntimeException failed) {
            // 5. Nothing changed: the task is still theirs, to try again
            log.error("Could not close {}", procedure.reference(), failed);
            throw new ClosingFailedException(failed);
        }
        // Someone acted first: this person, a moment ago, or whoever undid the step before
        return closed.orElseGet(() -> lateComer(task, procedure, person));
    }

    // Closing is the final validation's own action, and its approval ends the workflow
    private static void mustBeFinalValidation(WorkflowSpecification specification, StepSpecification step) {
        if (!FINAL_VALIDATION.equals(step.plugin().name())) {
            throw new InvalidDecisionException("The step «" + step.name() + "» is not a final validation");
        }
        if (!(Workflows.destination(specification, step.id(), Outcome.APPROVED.code())
                        .orElse(null)
                instanceof End)) {
            throw new InvalidDecisionException("The final validation «" + step.name() + "» does not end the workflow");
        }
    }

    // The task is no longer open. If this person closed it, they are answered as the first time,
    // with nothing written; anyone else is told who acted first.
    private Closed lateComer(Task task, Procedure procedure, Person person) {
        UUID me = person.id();
        Task now = tasks.find(task.id()).orElse(task);
        boolean closedByMe = Outcome.APPROVED.code().equals(now.outcome())
                && auditLog.last(CLOSED, task.id())
                        .map(entry -> me.equals(entry.actor()))
                        .orElse(false);
        if (!closedByMe) {
            throw decisions.alreadyDecided(task, person);
        }
        GeneratedDocuments.Document document = documents
                .of(procedure.id())
                .orElseThrow(() -> new IllegalStateException(
                        "The closed procedure " + procedure.reference() + " has no document"));
        return closed(
                task,
                procedure,
                document.filename(),
                procedures.request(procedure.id()).requester());
    }

    private static Closed closed(Task task, Procedure procedure, String filename, RequestData.Requester requester) {
        return new Closed(task.id(), procedure.reference(), filename, requester.name(), requester.jobTitle());
    }

    // «Valor a reembolsar» of the last approval that answered it: Finance's, at its review step
    private BigDecimal toReimburse(UUID procedure, WorkflowSpecification specification) {
        BigDecimal value = null;
        for (StepAnswers.Given given : stepAnswers.approved(procedure, specification)) {
            for (FieldSpecification question :
                    Workflows.step(specification, given.step()).fields()) {
                if (ReimbursementOrder.VALOR_A_REEMBOLSAR.equalsIgnoreCase(
                                question.label().strip())
                        && given.answers().get(question.id()) instanceof Number number) {
                    value = new BigDecimal(number.toString());
                }
            }
        }
        return value;
    }
}
