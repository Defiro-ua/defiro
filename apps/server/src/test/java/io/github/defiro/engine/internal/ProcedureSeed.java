package io.github.defiro.engine.internal;

import io.github.defiro.identity.Person;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * TEST ONLY. Stands in for UC13 (Dinis), the request form: it starts and submits a request the way
 * UC13's handoff (docs/uc13-engine-handoff.md, «A request, from start to submission») says the
 * Engine will, so the review stories (UC17, UC18, UC19) can run before UC13's start and submit
 * exist. When they do, the acceptance tests submit through them and this class goes away.
 */
@Component
public class ProcedureSeed {

    private final JdbcClient jdbc;
    private final JsonMapper json;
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
            JsonMapper json,
            SpecificationVersions versions,
            Files files,
            Tasks tasks,
            Procedures procedures,
            AuditLog auditLog,
            Waits waits,
            GeneratedDocuments generatedDocuments,
            PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.json = json;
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
        UUID procedure = UUID.randomUUID();
        // Started: the procedure, its reference and its requester
        jdbc.sql("""
                        insert into engine.procedure (id, draft, version, specification, reference, current_step, requester)
                        values (:id, :draft, :version, cast(:specification as jsonb), :reference, :step, :requester)""")
                .param("id", procedure)
                .param("draft", draft)
                .param("version", version)
                .param("specification", json.writeValueAsString(specification))
                .param("reference", reference)
                .param("step", Workflows.request(specification).id())
                .param("requester", requester)
                .update();
        jdbc.sql("insert into engine.participant (procedure, person) values (:procedure, :person)")
                .param("procedure", procedure)
                .param("person", requester)
                .update();
        // Submitted: version 1 of the answers, and the procedure moves to the first review step
        addVersion(procedure, 1, as, answers);
        jdbc.sql("""
                        update engine.procedure set state = :state, current_step = :step, submitted_at = now()
                        where id = :id""")
                .param("state", Procedures.IN_PROGRESS)
                .param("step", nextStep.id())
                .param("id", procedure)
                .update();
        UUID task = tasks.open(procedure, requester, as.unit(), nextStep);
        auditLog.append(requester, AuditLog.REQUESTER, procedure, "submitted", null, said(1, as));
        return new Submitted(procedure, task);
    }

    /** A file attached to the request as it is now, as UC15 (Dinis) will do. */
    public UUID attach(Submitted request, String filename, byte[] content) {
        return attach(
                request.procedure(), procedures.request(request.procedure()).version(), filename, content);
    }

    /**
     * A file attached to the request as it is now, with the id its answers already name: UC15's
     * expenses and certificate are answers that hold the ids of their files (UC22's design).
     */
    public void attach(Submitted request, UUID id, String filename, byte[] content) {
        files.store(
                id, request.procedure(), procedures.request(request.procedure()).version(), filename, content);
    }

    /**
     * Stands in for UC15 and UC20 (Dinis): the request's next version of the data has the same
     * answers but no expenses. Seeded as is: no history entry, no task changes, as only the data a
     * reviewer opens is under test.
     */
    @Transactional
    public void withoutExpenses(String reference) {
        UUID procedure = procedures.find(reference).orElseThrow().id();
        RequestData request = procedures.request(procedure);
        Map<String, Object> answers = new LinkedHashMap<>(request.answers());
        answers.remove("despesas");
        addVersion(procedure, request.version() + 1, request.requester(), answers);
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

    private UUID attach(UUID procedure, int version, String filename, byte[] content) {
        return files.store(procedure, version, filename, content).id();
    }

    /**
     * Stands in for UC20 (Dinis): the requester corrects the request and resubmits it. The answers
     * are its next version, which the files it adds come with; the request goes back to its first
     * review step (UC20 #6), with a new task. While the reviewer who returned it is changing their
     * undone return, it is refused, as UC20's resubmission must (see Waits).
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
        addVersion(request.procedure(), version, as, answers);
        List<UUID> added = newFiles.entrySet().stream()
                .map(file -> attach(request.procedure(), version, file.getKey(), file.getValue()))
                .toList();
        tasks.openOf(request.procedure()).forEach(open -> tasks.withdraw(open.id(), requester));
        // A returned request goes on again (UC18)
        procedures.goOnAt(request.procedure(), firstReview.id());
        UUID task = tasks.open(request.procedure(), requester, as.unit(), firstReview);
        auditLog.append(
                requester, AuditLog.REQUESTER, request.procedure(), History.RESUBMITTED, null, said(version, as));
        return new Resubmitted(new Submitted(request.procedure(), task), version, added);
    }

    public record Resubmitted(Submitted request, int version, List<UUID> newFiles) {}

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
        UUID me = PersonIds.of(person);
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
            generatedDocuments.record(
                    procedure, filename, mediaType, key, Digests.sha256(content), OffsetDateTime.now());
        });
    }

    private void addVersion(UUID procedure, int version, RequestData.Requester as, Map<String, Object> answers) {
        jdbc.sql("""
                        insert into engine.request_data (procedure, version, answers, requester)
                        values (:procedure, :version, cast(:answers as jsonb), cast(:requester as jsonb))""")
                .param("procedure", procedure)
                .param("version", version)
                .param("answers", json.writeValueAsString(answers))
                .param("requester", json.writeValueAsString(as))
                .update();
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
