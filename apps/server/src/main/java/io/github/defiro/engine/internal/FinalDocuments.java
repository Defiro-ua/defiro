package io.github.defiro.engine.internal;

import io.github.defiro.identity.Person;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * UC23: the final document of a closed procedure, for its participants to open and download. It is
 * read as it was generated when the procedure was closed, never generated again.
 */
@Component
class FinalDocuments {

    private final Procedures procedures;
    private final GeneratedDocuments generatedDocuments;
    private final AuditLog auditLog;

    FinalDocuments(Procedures procedures, GeneratedDocuments generatedDocuments, AuditLog auditLog) {
        this.auditLog = auditLog;
        this.procedures = procedures;
        this.generatedDocuments = generatedDocuments;
    }

    /** The document, and its bytes as they were generated. */
    record Opened(GeneratedDocuments.Document document, byte[] content) {}

    /**
     * The final document of the procedure, once it is closed and has one. Only its requester and
     * whoever closed it may open it, which is stricter than opening the request (UC17): the others
     * are refused, even if they approved an earlier step. They are refused before anything is said
     * about the procedure, so that they can't learn whether it is closed.
     */
    Optional<Opened> open(String reference, Person person) {
        UUID me = PersonIds.of(person);
        return procedures.find(reference).flatMap(procedure -> {
            if (!procedure.requester().equals(me) && !closedBy(procedure, me)) {
                throw new NotAllowedException();
            }
            if (!Procedures.CLOSED.equals(procedure.state())) {
                return Optional.empty();
            }
            return generatedDocuments
                    .of(procedure.id())
                    .map(document -> new Opened(document, generatedDocuments.content(document)));
        });
    }

    // The closing is the newest approval of a procedure that is closed now: an approval that was
    // undone, or an earlier one, closed nothing.
    private boolean closedBy(Procedures.Procedure procedure, UUID person) {
        return Procedures.CLOSED.equals(procedure.state())
                && auditLog.latest(procedure.id(), Outcome.APPROVED.code())
                        .map(entry -> person.equals(entry.actor()))
                        .orElse(false);
    }
}
