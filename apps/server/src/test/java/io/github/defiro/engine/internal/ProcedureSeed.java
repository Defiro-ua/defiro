package io.github.defiro.engine.internal;

import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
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
 * counter. A returned request is sent again with UC20's own code (Corrections).
 */
@Component
public class ProcedureSeed {

    private final JdbcClient jdbc;
    private final SpecificationVersions versions;
    private final Files files;
    private final Tasks tasks;
    private final Procedures procedures;
    private final AuditLog auditLog;

    ProcedureSeed(
            JdbcClient jdbc,
            SpecificationVersions versions,
            Files files,
            Tasks tasks,
            Procedures procedures,
            AuditLog auditLog) {
        this.jdbc = jdbc;
        this.versions = versions;
        this.files = files;
        this.tasks = tasks;
        this.procedures = procedures;
        this.auditLog = auditLog;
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
        return files.store(request.procedure(), version(request), filename, content)
                .id();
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
