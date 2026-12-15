package io.github.defiro.engine.internal;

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
    record Opened(GeneratedDocuments.Document document, byte[] content) {

        // By the bytes, not the array
        @Override
        public boolean equals(Object other) {
            return other instanceof Opened that
                    && document.equals(that.document)
                    && java.util.Arrays.equals(content, that.content);
        }

        @Override
        public int hashCode() {
            return 31 * document.hashCode() + java.util.Arrays.hashCode(content);
        }

        @Override
        public String toString() {
            return "Opened[document=" + document + ", content=" + content.length + " bytes]";
        }
    }

    /**
     * The final document of the procedure, once it is closed and has one. Only its requester and
     * whoever closed it may open it, which is stricter than opening the request (UC17): the others
     * are refused, even if they approved an earlier step. They are refused before anything is said
     * about the procedure, so that they can't learn whether it is closed.
     */
    Optional<Opened> open(String reference, Person person) {
        UUID me = person.id();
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

    // The closing entry of a procedure that is closed now: a closing is final, and the only one
    private boolean closedBy(Procedures.Procedure procedure, UUID person) {
        return Procedures.CLOSED.equals(procedure.state())
                && auditLog.latest(procedure.id(), Closings.CLOSED)
                        .map(entry -> person.equals(entry.actor()))
                        .orElse(false);
    }
}
