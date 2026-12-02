package io.github.defiro.engine.internal;

import io.github.defiro.identity.Person;
import io.github.defiro.spec.WorkflowSpecification;
import java.time.Clock;
import java.time.OffsetDateTime;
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
     * A request just started: its reference, and the requester as the request will show them,
     * from their profile, which they cannot change in the request.
     */
    record Started(String reference, RequestData.Requester requester) {}

    private final SpecificationVersions versions;
    private final Candidates candidates;
    private final References references;
    private final Procedures procedures;
    private final Clock clock;

    NewRequests(
            SpecificationVersions versions,
            Candidates candidates,
            References references,
            Procedures procedures,
            Clock clock) {
        this.versions = versions;
        this.candidates = candidates;
        this.references = references;
        this.procedures = procedures;
        this.clock = clock;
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

    /** The requester as their profile has them now: the «Requerente» of the request. */
    static RequestData.Requester requesterOf(Person person) {
        return new RequestData.Requester(person.name(), person.jobTitle(), person.unit(), person.manager());
    }
}
