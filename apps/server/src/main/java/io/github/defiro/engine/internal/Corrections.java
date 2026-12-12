package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.PendingFiles.PendingFile;
import io.github.defiro.engine.internal.Procedures.Procedure;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.StepSpecification;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * A requester corrects the request that came back to them and sends it again (UC20). The answers
 * of the last version are where they start from; the new ones are the next version, checked as
 * UC13 checks them, and the request starts again from the workflow's first review step.
 */
@Component
class Corrections {

    /** A request of this person that came back to be corrected, as their inbox shows it. */
    record ReturnedRequest(String reference, String workflow, String by, List<String> reasons, OffsetDateTime at) {}

    /** A file the request has from a version already submitted, in the files field with the id field. */
    record KeptFile(UUID id, String field, String filename) {}

    /**
     * The request to correct: the questions of its form, the answers of its last version, its
     * files, who sent it back and why, and their notes on its fields.
     */
    record Correction(
            String reference,
            String workflow,
            RequestData.Requester requester,
            List<FieldSpecification> fields,
            int version,
            Map<String, Object> answers,
            List<KeptFile> files,
            List<PendingFile> attached,
            Requests.Decision returned,
            List<Notes.NoteFrom> notes) {}

    /** The request sent again, as the version it now is, and the step it went to. */
    record Resubmitted(String reference, int version, String step, String handledBy) {}

    private final Procedures procedures;
    private final Requests requests;
    private final Files files;
    private final PendingFiles pendingFiles;
    private final Tasks tasks;
    private final Waits waits;
    private final AuditLog auditLog;
    private final Failures failures;
    private final OrganizationPeople people;

    Corrections(
            Procedures procedures,
            Requests requests,
            Files files,
            PendingFiles pendingFiles,
            Tasks tasks,
            Waits waits,
            AuditLog auditLog,
            Failures failures,
            OrganizationPeople people) {
        this.procedures = procedures;
        this.requests = requests;
        this.files = files;
        this.pendingFiles = pendingFiles;
        this.tasks = tasks;
        this.waits = waits;
        this.auditLog = auditLog;
        this.failures = failures;
        this.people = people;
    }

    /** The requests of this person that came back to them to be corrected, the oldest first. */
    public List<ReturnedRequest> returnedTo(Person person) {
        return procedures.returnedTo(person.id()).stream()
                .flatMap(procedure -> requests.whyReturned(procedure).stream()
                        .map(why -> new ReturnedRequest(
                                procedure.reference(),
                                procedure.specification().name(),
                                why.decision().by(),
                                why.decision().reasons(),
                                why.at())))
                .toList();
    }

    /**
     * The request to correct, or empty if this person has no request with this reference to correct.
     *
     * @throws WaitException while the reviewer who returned it is undoing that (UC18)
     */
    public Optional<Correction> correction(String reference, Person person) {
        return procedures
                .find(reference)
                .filter(procedure -> procedure.requester().equals(person.id()))
                .map(procedure -> {
                    waits.forRequester(procedure.id()).ifPresent(who -> {
                        throw new WaitException(who);
                    });
                    return procedure;
                })
                .flatMap(procedure -> requests.whyReturned(procedure).map(why -> {
                    List<FieldSpecification> fields =
                            Workflows.request(procedure.specification()).fields();
                    RequestData last = procedures.request(procedure.id());
                    return new Correction(
                            reference,
                            procedure.specification().name(),
                            people.requester(person.id()),
                            fields,
                            last.version(),
                            last.answers(),
                            keptFiles(fields, last.answers()),
                            pendingFiles.of(procedure.id()),
                            why.decision(),
                            why.notes());
                }));
    }

    /**
     * The requester sends the corrected request again: the next version of its data, with the
     * requester as their profile has them now and the files of the last version and the new ones.
     * Any task still open on it is withdrawn, and the workflow's first review step gets a new one.
     *
     * @param expectedVersion the version the requester corrected, or null if they do not say
     * @return the request, or empty if this person made no request with this reference
     * @throws OldCorrectionException if that is not the last version: it was corrected since, in
     *     another tab
     * @throws InvalidAnswersException if the answers do not fit the request's form
     * @throws NotReturnedException if the request is not waiting to be corrected
     * @throws WaitException while the reviewer who returned it is undoing that (UC18)
     * @throws NobodyToHandleException if nobody can handle the first review step: nothing is
     *     sent, and the history keeps the attempt
     */
    @Transactional
    public Optional<Resubmitted> resubmit(
            String reference, Integer expectedVersion, Map<String, Object> answers, Person person) {
        UUID requester = person.id();
        Optional<Procedure> found =
                procedures.findToChange(reference).filter(p -> p.requester().equals(requester));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Procedure procedure = found.get();
        waits.forRequester(procedure.id()).ifPresent(who -> {
            throw new WaitException(who);
        });
        if (!Procedures.RETURNED.equals(procedure.state())) {
            throw new NotReturnedException(reference);
        }
        RequestData last = procedures.request(procedure.id());
        if (expectedVersion == null || expectedVersion != last.version()) {
            throw new OldCorrectionException(reference, last.version());
        }
        StepSpecification request = Workflows.request(procedure.specification());
        Map<String, Object> kept =
                Answers.checked(request.fields(), answers, filesOf(request.fields(), last.answers(), procedure.id()));
        StepSpecification next = NewRequests.firstReview(procedure);
        RequestData.Requester as = people.requester(requester);
        int version = last.version() + 1;
        tasks.openOf(procedure.id()).forEach(open -> tasks.withdraw(open.id(), requester));
        try {
            tasks.open(procedure.id(), requester, as.unit(), next);
        } catch (NobodyToHandleException nobody) {
            failures.record(requester, AuditLog.REQUESTER, procedure.id(), null, NewRequests.failed(as, request, next));
            throw nobody;
        }
        procedures.addVersion(procedure.id(), version, as, kept);
        pendingFiles.submitted(procedure.id(), version);
        procedures.goOnAt(procedure.id(), next.id());
        auditLog.append(
                requester,
                AuditLog.REQUESTER,
                procedure.id(),
                History.RESUBMITTED,
                null,
                resubmitted(version, as, next));
        return Optional.of(new Resubmitted(reference, version, next.name(), next.handledBy()));
    }

    // The files of each files field: those of the last version, then those attached since
    private Map<String, List<UUID>> filesOf(List<FieldSpecification> fields, Map<String, Object> last, UUID procedure) {
        Map<String, List<UUID>> byField = new LinkedHashMap<>();
        keptFiles(fields, last)
                .forEach(file -> byField.computeIfAbsent(file.field(), field -> new ArrayList<>())
                        .add(file.id()));
        pendingFiles
                .byField(procedure)
                .forEach((field, ids) ->
                        byField.computeIfAbsent(field, f -> new ArrayList<>()).addAll(ids));
        return byField;
    }

    // The files the last version has, by the files fields whose answers list them (UC15)
    private List<KeptFile> keptFiles(List<FieldSpecification> fields, Map<String, Object> answers) {
        List<KeptFile> kept = new ArrayList<>();
        for (FieldSpecification field : fields) {
            if (Answers.FILES.equals(field.type()) && answers.get(field.id()) instanceof List<?> ids) {
                ids.stream()
                        .map(id -> files.find(UUID.fromString(id.toString())))
                        .flatMap(Optional::stream)
                        .forEach(file -> kept.add(new KeptFile(file.id(), field.id(), file.filename())));
            }
        }
        return kept;
    }

    // The resubmission in the history: the version, who sent it as they were then, and where it went
    private static Map<String, Object> resubmitted(int version, RequestData.Requester as, StepSpecification next) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("version", version);
        details.put("name", as.name());
        details.put("jobTitle", as.jobTitle());
        details.put(Decisions.NEXT_STEP, next.name());
        details.put(Decisions.HANDLED_BY, next.handledBy());
        return details;
    }
}
