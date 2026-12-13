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
import org.springframework.transaction.annotation.Transactional;

/**
 * TEST ONLY. A request submitted for the review stories (UC17, UC18, UC19), with the reference,
 * the requester and the first review step the test chooses. It starts and submits it with UC13's
 * own code (Procedures), only without UC13's checks (NewRequests), so a test needs no form and no
 * counter. The resubmission stands in for UC20 (Dinis) until it exists.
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

    ProcedureSeed(
            JdbcClient jdbc,
            SpecificationVersions versions,
            Files files,
            Tasks tasks,
            Procedures procedures,
            AuditLog auditLog,
            Waits waits) {
        this.jdbc = jdbc;
        this.versions = versions;
        this.files = files;
        this.tasks = tasks;
        this.procedures = procedures;
        this.auditLog = auditLog;
        this.waits = waits;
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
        auditLog.append(requester, AuditLog.REQUESTER, procedure, "submitted", null, said(1, as));
        return new Submitted(procedure, task);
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
        return attach(
                request.procedure(), procedures.request(request.procedure()).version(), filename, content);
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
        procedures.addVersion(request.procedure(), version, as, answers);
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
