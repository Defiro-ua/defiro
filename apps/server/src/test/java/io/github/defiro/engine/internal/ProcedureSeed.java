package io.github.defiro.engine.internal;

import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * TEST ONLY. A request submitted for the review stories (UC17, UC18, UC19), with the reference,
 * the requester and the first review step the test chooses. It starts and submits it with UC13's
 * own code (Procedures), only without UC13's checks (NewRequests), so a test needs no form and no
 * counter. A returned request is sent again with UC20's own code (Corrections), or, where a test
 * needs a seeded request sent again without UC20's checks, with {@link #resubmit}.
 */
@Component
public class ProcedureSeed {

    private final JdbcClient jdbc;
    private final SpecificationVersions versions;
    private final Files files;
    private final Tasks tasks;
    private final Procedures procedures;
    private final AuditLog auditLog;
    private final Waits waits;
    private final GeneratedDocuments generatedDocuments;
    private final TransactionTemplate transaction;

    ProcedureSeed(
            JdbcClient jdbc,
            SpecificationVersions versions,
            Files files,
            Tasks tasks,
            Procedures procedures,
            AuditLog auditLog,
            Waits waits,
            GeneratedDocuments generatedDocuments,
            PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.versions = versions;
        this.files = files;
        this.tasks = tasks;
        this.procedures = procedures;
        this.auditLog = auditLog;
        this.waits = waits;
        this.generatedDocuments = generatedDocuments;
        this.transaction = new TransactionTemplate(transactions);
    }

    /** The submitted request, and the task of the step it waits at. */
    public record Submitted(UUID procedure, UUID task) {}

    /**
     * Gives a review step one more question (UC04, #92) in the request's own copy of the workflow, as
     * if the workflow had it when the request was submitted: the copy is what the Engine follows.
     */
    @Transactional
    public void ask(Submitted request, String step, String id, String label, String type) {
        int changed = jdbc.sql("""
                        update engine.procedure p
                        set specification = jsonb_set(
                                p.specification,
                                array['steps', s.k::text, 'fields'],
                                (p.specification #> array['steps', s.k::text, 'fields'])
                                        || jsonb_build_array(jsonb_build_object(
                                                'id', :id, 'label', :label, 'type', :type, 'required', true,
                                                'options', '[]'::jsonb, 'screen', null, 'after', null)))
                        from (select e.k - 1 as k
                              from engine.procedure q,
                                   jsonb_array_elements(q.specification -> 'steps') with ordinality as e (step, k)
                              where q.id = :procedure and e.step ->> 'name' = :step) s
                        where p.id = :procedure""")
                .param("procedure", request.procedure())
                .param("step", step)
                .param("id", id)
                .param("label", label)
                .param("type", type)
                .update();
        if (changed != 1) {
            throw new IllegalArgumentException("The request's workflow has no step " + step);
        }
    }

    /**
     * A request submitted on the given version of a workflow, waiting at the step after the
     * request's, in the inbox of that step's candidates. A request with the same reference from an
     * earlier scenario is removed first.
     *
     * @param requester who submits it, by their id in defiro
     * @param as the requester as they are at the submission
     * @param answers by the id of the form's question, as UC13 keeps them
     */
    @Transactional
    public Submitted submit(
            String reference,
            UUID draft,
            int version,
            StepSpecification nextStep,
            UUID requester,
            RequestData.Requester as,
            Map<String, Object> answers) {
        forget(reference);
        WorkflowSpecification specification = versions.version(draft, version).orElseThrow();
        // Started: the procedure, its reference and its requester
        UUID procedure = procedures.start(
                draft,
                new SpecificationVersions.Version(version, specification),
                reference,
                requester,
                OffsetDateTime.now());
        // Submitted: version 1 of the answers, and the procedure moves to the first review step
        procedures.addVersion(procedure, 1, as, answers);
        procedures.submitted(procedure, nextStep.id(), OffsetDateTime.now());
        UUID task = tasks.open(procedure, requester, as.unit(), nextStep);
        auditLog.append(requester, AuditLog.REQUESTER, procedure, "submitted", null, submitted(as, nextStep));
        return new Submitted(procedure, task);
    }

    // As UC13 writes it (NewRequests): the version, who submitted it, and the step it went to
    private static Map<String, Object> submitted(RequestData.Requester as, StepSpecification next) {
        Map<String, Object> details = said(1, as);
        details.put(Decisions.NEXT_STEP, next.name());
        details.put(Decisions.HANDLED_BY, next.handledBy());
        return details;
    }

    /**
     * The task the request waits at now, as the Engine has it: after a resubmission (UC20) it is a
     * new one. Empty while no task is open, as when the request was returned.
     */
    public Optional<UUID> openTask(Submitted request) {
        return tasks.openOf(request.procedure()).stream().findFirst().map(Tasks.OpenTask::id);
    }

    /** The version the request's data is at now: 1 when submitted, one more with each resubmission. */
    public int version(Submitted request) {
        return procedures.request(request.procedure()).version();
    }

    /** The id of the request's file with this name, attached with any of its versions. */
    public Optional<UUID> fileId(Submitted request, String filename) {
        return files.of(request.procedure()).stream()
                .filter(file -> file.filename().equals(filename))
                .findFirst()
                .map(Files.StoredFile::id);
    }

    /** A file attached to the request as it is now, as UC15 (Dinis) will do. */
    public UUID attach(Submitted request, String filename, byte[] content) {
        return attach(request.procedure(), version(request), filename, content);
    }

    private UUID attach(UUID procedure, int version, String filename, byte[] content) {
        return files.store(procedure, version, filename, content).id();
    }

    /**
     * The requester corrects the request and resubmits it, as UC20's Corrections does, only without
     * its checks: a seeded request has no answers for the form's files questions, which Corrections
     * would ask for. The answers are its next version, which the files it adds come with; the request
     * goes back to its first review step, with a new task, and the history gets the entry Corrections
     * writes. While the reviewer who returned it is changing their undone return, it is refused, as
     * Corrections does (see Waits).
     *
     * @return the request, with the task of the step it now waits at, the version it became and the
     *     ids of the files it added
     */
    @Transactional
    public Resubmitted resubmit(
            Submitted request,
            RequestData.Requester as,
            Map<String, Object> answers,
            Map<String, byte[]> newFiles,
            StepSpecification firstReview) {
        waits.forRequester(request.procedure()).ifPresent(who -> {
            throw new WaitException(who);
        });
        UUID requester = procedures.find(request.procedure()).orElseThrow().requester();
        int version = procedures.request(request.procedure()).version() + 1;
        procedures.addVersion(request.procedure(), version, as, answers);
        List<UUID> added = newFiles.entrySet().stream()
                .map(file -> attach(request.procedure(), version, file.getKey(), file.getValue()))
                .toList();
        tasks.openOf(request.procedure()).forEach(open -> tasks.withdraw(open.id(), requester));
        // A returned request goes on again (UC18)
        procedures.goOnAt(request.procedure(), firstReview.id());
        UUID task = tasks.open(request.procedure(), requester, as.unit(), firstReview);
        auditLog.append(
                requester,
                AuditLog.REQUESTER,
                request.procedure(),
                History.RESUBMITTED,
                null,
                resubmitted(version, as, firstReview));
        return new Resubmitted(new Submitted(request.procedure(), task), version, added);
    }

    // As UC20 writes it (Corrections): the version, who sent it, and the step it went to
    private static Map<String, Object> resubmitted(int version, RequestData.Requester as, StepSpecification next) {
        Map<String, Object> details = said(version, as);
        details.put(Decisions.NEXT_STEP, next.name());
        details.put(Decisions.HANDLED_BY, next.handledBy());
        return details;
    }

    /**
     * Stands in for UC22 (Bernardo): the reviewer who took the last step's task validates the request
     * and closes the procedure. The task is completed as approved, the procedure ends as closed, and
     * the history gets the entry UC22 will write: {@code closed}, by the reviewer, on that task.
     */
    @Transactional
    public void close(String reference, UUID actor, String name, String jobTitle) {
        Procedures.Procedure procedure = procedures.find(reference).orElseThrow();
        Tasks.OpenTask open = tasks.openOf(procedure.id()).getFirst();
        if (!tasks.decide(open.id(), Outcome.APPROVED.code(), actor)) {
            throw new IllegalStateException(name + " has not taken the task of " + open.stepName());
        }
        procedures.end(procedure.id(), Procedures.CLOSED);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", name);
        details.put("jobTitle", jobTitle);
        details.put("step", open.stepName());
        auditLog.append(actor, AuditLog.REVIEWER, procedure.id(), History.CLOSED, open.id(), details);
    }

    public record Resubmitted(Submitted request, int version, List<UUID> newFiles) {}
    /**
     * A file attached to the request as it is now, with the id its answers already name: UC15's
     * expenses and certificate are answers that hold the ids of their files (UC22's design).
     */
    public void attach(Submitted request, UUID id, String filename, byte[] content) {
        files.store(id, request.procedure(), version(request), filename, content);
    }

    /**
     * The request's next version of the data has the same answers but no expenses. Seeded as is: no
     * history entry, no task changes, as only the data a reviewer opens is under test.
     */
    @Transactional
    public void withoutExpenses(String reference) {
        UUID procedure = procedures.find(reference).orElseThrow().id();
        RequestData request = procedures.request(procedure);
        Map<String, Object> answers = new LinkedHashMap<>(request.answers());
        answers.remove("despesas");
        procedures.addVersion(procedure, request.version() + 1, request.requester(), answers);
    }

    /** The final document of a procedure, as it was stored: its filename and its bytes. */
    public record StoredDocument(String filename, byte[] content) {}

    /** The final document of the procedure, read from the File store, if it has one. */
    public Optional<StoredDocument> document(String reference) {
        UUID procedure = procedures.find(reference).orElseThrow().id();
        return generatedDocuments
                .of(procedure)
                .map(document -> new StoredDocument(document.filename(), generatedDocuments.content(document)));
    }

    /**
     * The closed procedure was closed at this time, not now. Its history only ever grows (UC13), so
     * the approval that closed it keeps the time it was made. The closing entry UC22 writes is added
     * for whoever approved last, as the seed's stand-in for a closing.
     */
    @Transactional
    public void closedAt(String reference, OffsetDateTime at) {
        jdbc.sql("update engine.procedure set closed_at = :at where reference = :reference and state = :closed")
                .param("at", at)
                .param("reference", reference)
                .param("closed", Procedures.CLOSED)
                .update();
        UUID procedure = procedures.find(reference).orElseThrow().id();
        auditLog.latest(procedure, Outcome.APPROVED.code()).ifPresent(approved -> {
            Map<String, Object> details = new LinkedHashMap<>(approved.details());
            details.put(Closings.DATES_ACCEPTED, false);
            auditLog.append(
                    approved.actor(), AuditLog.REVIEWER, procedure, Closings.CLOSED, approved.task(), details, at);
        });
    }

    /**
     * Stands in for UC22: the task is decided as approved, and the procedure closed, by this person
     * (who took the task), with the entries a closing writes.
     */
    public void closed(UUID task, Person person, OffsetDateTime at) {
        UUID me = person.id();
        Tasks.Task closing = tasks.find(task).orElseThrow();
        transaction.executeWithoutResult(status -> {
            tasks.decide(task, Outcome.APPROVED.code(), me);
            procedures.close(closing.procedure(), at);
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("name", person.name());
            details.put("jobTitle", person.jobTitle());
            details.put("step", closing.step());
            details.put(Decisions.SENT_NOTES, 0);
            details.put(Closings.DATES_ACCEPTED, false);
            auditLog.append(me, AuditLog.REVIEWER, closing.procedure(), Closings.CLOSED, task, details, at);
        });
    }

    /** Stands in for UC22: the final document generated when the procedure was closed. */
    public void generated(String reference, String filename, String mediaType, byte[] content) {
        UUID procedure = procedures.find(reference).orElseThrow().id();
        transaction.executeWithoutResult(status -> {
            String key = generatedDocuments.reserve();
            generatedDocuments.put(key, content);
            generatedDocuments.record(procedure, filename, mediaType, key, Files.sha256(content), OffsetDateTime.now());
        });
    }

    // The version, and who submitted it as they were then
    private static Map<String, Object> said(int version, RequestData.Requester as) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("version", version);
        details.put("name", as.name());
        details.put("jobTitle", as.jobTitle());
        return details;
    }

    // The history and the submitted data only ever grow (UC13): no row of them can be deleted. A
    // TRUNCATE is no deletion of rows, so it starts afresh with every procedure, which only the
    // tests ever do.
    private void forget(String reference) {
        boolean known = jdbc.sql("select exists (select 1 from engine.procedure where reference = :reference)")
                .param("reference", reference)
                .query(Boolean.class)
                .single();
        if (known) {
            jdbc.sql("truncate engine.procedure, engine.file_content cascade").update();
        }
    }
}
