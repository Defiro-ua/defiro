package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.Procedures.Procedure;
import io.github.defiro.engine.internal.Workflows.Review;
import io.github.defiro.identity.Person;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.text.Collator;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * A requester's new request (UC13): started on the workflow's latest version, then submitted to
 * the workflow's first review step.
 */
@Component
class NewRequests {

    /**
     * A workflow the person may start, as «Novo pedido» shows it.
     *
     * @param workflow the Designer's draft, which names the workflow across its versions
     * @param path the names of its steps, the request's first
     * @param days the working days its steps may take in all, from their deadlines
     */
    record Startable(UUID workflow, String name, List<String> path, int days) {}

    /**
     * A request just started: its reference, and the requester as the request will show them,
     * from their profile, which they cannot change in the request.
     */
    record Started(String reference, RequestData.Requester requester) {}

    /**
     * The form of a request started and not submitted yet: the workflow's name, the requester as
     * their profile has them now, the questions of the request step, in their order, and the files
     * attached so far (UC15).
     */
    record Form(
            String reference,
            String workflow,
            RequestData.Requester requester,
            List<FieldSpecification> fields,
            List<PendingFiles.PendingFile> files) {}

    /** A request just submitted, and the step it went to, with who handles it. */
    record Submitted(String reference, String step, String handledBy) {}

    static final String SUBMITTED = "submitted";

    private final SpecificationVersions versions;
    private final Candidates candidates;
    private final References references;
    private final Procedures procedures;
    private final PendingFiles pendingFiles;
    private final Tasks tasks;
    private final AuditLog auditLog;
    private final Failures failures;
    private final Clock clock;

    NewRequests(
            SpecificationVersions versions,
            Candidates candidates,
            References references,
            Procedures procedures,
            PendingFiles pendingFiles,
            Tasks tasks,
            AuditLog auditLog,
            Failures failures,
            Clock clock) {
        this.versions = versions;
        this.candidates = candidates;
        this.references = references;
        this.procedures = procedures;
        this.pendingFiles = pendingFiles;
        this.tasks = tasks;
        this.auditLog = auditLog;
        this.failures = failures;
        this.clock = clock;
    }

    /** The workflows the person may start, by name, each at its latest version (UC13, UC05). */
    public List<Startable> startable(Person person) {
        Collator byName = Collator.getInstance(Locale.forLanguageTag("pt-PT"));
        return versions.latestOfEach().stream()
                .filter(latest -> candidates.mayRequest(
                        Workflows.request(latest.version().specification()).handledBy(), person))
                .map(latest -> startable(latest.draft(), latest.version().specification()))
                .sorted(Comparator.comparing(Startable::name, byName))
                .toList();
    }

    private static Startable startable(UUID draft, WorkflowSpecification specification) {
        List<StepSpecification> steps = specification.steps();
        int days = steps.stream()
                .skip(1)
                .map(StepSpecification::deadline)
                .filter(Objects::nonNull)
                .mapToInt(Integer::intValue)
                .sum();
        return new Startable(
                draft,
                specification.name(),
                steps.stream().map(StepSpecification::name).toList(),
                days);
    }

    /**
     * The person starts a request on the workflow's latest version. It gets its reference now, and
     * waits for them to submit it.
     *
     * @param draft the Designer's draft, which names the workflow across its versions
     * @return the request, or empty if the workflow was never deployed
     * @throws NotAllowedException if the person may not make the workflow's requests
     */
    @Transactional
    public Optional<Started> start(UUID draft, Person person) {
        Optional<SpecificationVersions.Version> latest = versions.latest(draft);
        if (latest.isEmpty()) {
            return Optional.empty();
        }
        WorkflowSpecification specification = latest.get().specification();
        if (!candidates.mayRequest(Workflows.request(specification).handledBy(), person)) {
            throw new NotAllowedException();
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        String reference = references.next(References.codeOf(specification.name()), now.getYear());
        procedures.start(draft, latest.get(), reference, PersonIds.of(person), now);
        return Optional.of(new Started(reference, requesterOf(person)));
    }

    /** The form of the request this person started, or empty if they started none with this reference or it was submitted. */
    public Optional<Form> form(String reference, Person person) {
        return procedures
                .find(reference)
                .filter(procedure -> procedure.requester().equals(PersonIds.of(person)))
                .filter(procedure -> Procedures.STARTED.equals(procedure.state()))
                .map(procedure -> new Form(
                        reference,
                        procedure.specification().name(),
                        requesterOf(person),
                        Workflows.request(procedure.specification()).fields(),
                        pendingFiles.of(procedure.id())));
    }

    /**
     * The requester submits the request they started. Its answers are version 1 of its data, with
     * the requester as their profile has them now and the files attached to it (UC15), and it goes
     * on to the workflow's first review step, whose candidates get a task.
     *
     * @return the request, or empty if the person started no request with this reference
     * @throws InvalidAnswersException if the answers do not fit the request's form
     * @throws AlreadySubmittedException if the request was already submitted
     * @throws NobodyToHandleException if nobody can handle the first review step: nothing is
     *     submitted, and the history keeps the attempt
     */
    @Transactional
    public Optional<Submitted> submit(String reference, Map<String, Object> answers, Person person) {
        UUID requester = PersonIds.of(person);
        Optional<Procedure> found =
                procedures.findToChange(reference).filter(p -> p.requester().equals(requester));
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Procedure procedure = found.get();
        if (!Procedures.STARTED.equals(procedure.state())) {
            throw new AlreadySubmittedException(reference);
        }
        StepSpecification request = Workflows.request(procedure.specification());
        Map<String, Object> kept = Answers.checked(request.fields(), answers, pendingFiles.byField(procedure.id()));
        StepSpecification next = firstReview(procedure);
        RequestData.Requester as = requesterOf(person);
        try {
            tasks.open(procedure.id(), requester, as.unit(), next);
        } catch (NobodyToHandleException nobody) {
            failures.record(requester, AuditLog.REQUESTER, procedure.id(), null, failed(as, request, next));
            throw nobody;
        }
        procedures.addVersion(procedure.id(), 1, as, kept);
        pendingFiles.submitted(procedure.id(), 1);
        procedures.submitted(procedure.id(), next.id(), OffsetDateTime.now(clock));
        auditLog.append(requester, AuditLog.REQUESTER, procedure.id(), SUBMITTED, null, submitted(as, next));
        return Optional.of(new Submitted(reference, next.name(), next.handledBy()));
    }

    /** The step a submitted request goes on to: the Designer only publishes a path where it is a review. */
    static StepSpecification firstReview(Procedure procedure) {
        StepSpecification request = Workflows.request(procedure.specification());
        return Workflows.destination(procedure.specification(), request.id(), SUBMITTED)
                .filter(Review.class::isInstance)
                .map(destination -> ((Review) destination).step())
                .orElseThrow(
                        () -> new IllegalStateException("The request of " + procedure.reference() + " goes nowhere"));
    }

    // The submission in the history: the version, who submitted it as they were then, and where it went
    private static Map<String, Object> submitted(RequestData.Requester as, StepSpecification next) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("version", 1);
        details.put("name", as.name());
        details.put("jobTitle", as.jobTitle());
        details.put(Decisions.NEXT_STEP, next.name());
        details.put(Decisions.HANDLED_BY, next.handledBy());
        return details;
    }

    // A submission that failed, as the history keeps a decision that failed (Decisions)
    static Map<String, Object> failed(RequestData.Requester as, StepSpecification request, StepSpecification next) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("name", as.name());
        details.put("jobTitle", as.jobTitle());
        details.put("step", request.name());
        details.put(Decisions.DECISION, SUBMITTED);
        details.put(Decisions.NEXT_STEP, next.name());
        details.put(Decisions.HANDLED_BY, next.handledBy());
        return details;
    }

    /** The requester as their profile has them now: the «Requerente» of the request. */
    static RequestData.Requester requesterOf(Person person) {
        return new RequestData.Requester(person.name(), person.jobTitle(), person.unit(), person.manager());
    }
}
