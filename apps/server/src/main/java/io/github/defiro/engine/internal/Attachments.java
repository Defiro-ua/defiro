package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.PendingFiles.PendingFile;
import io.github.defiro.engine.internal.Procedures.Procedure;
import io.github.defiro.spec.FieldSpecification;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The files a requester attaches to the request they started, before submitting it (UC15), or to
 * the request that came back to them, before sending it again (UC20): each
 * in one of the files fields of its form, a PDF, JPG or PNG of up to 10 MB, as the prototype has
 * it. They go with the request when it is submitted.
 */
@Component
class Attachments {

    /** 10 MB, the most a file may have */
    static final int MOST_BYTES = 10 * 1024 * 1024;

    private static final int LONGEST_NAME = 255;

    private final Procedures procedures;
    private final PendingFiles pending;
    private final Waits waits;
    private final Clock clock;

    Attachments(Procedures procedures, PendingFiles pending, Waits waits, Clock clock) {
        this.procedures = procedures;
        this.pending = pending;
        this.waits = waits;
        this.clock = clock;
    }

    /**
     * The requester attaches a file in a files field of the request they started.
     *
     * @return the file, or empty if the person started no request with this reference
     * @throws FileRefusedException if the field takes no files, or the file is not a PDF, JPG or
     *     PNG of up to 10 MB
     * @throws AlreadySubmittedException if the request was submitted
     * @throws WaitException while the reviewer who returned it is undoing that (UC18)
     */
    @Transactional
    public Optional<PendingFile> attach(
            String reference, String field, String filename, byte[] content, Person person) {
        Optional<Procedure> found = notSubmitted(reference, person);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Procedure procedure = found.get();
        FieldSpecification question = Workflows.request(procedure.specification()).fields().stream()
                .filter(candidate -> candidate.id().equals(field))
                .findFirst()
                .orElseThrow(() -> new FileRefusedException(Answers.NOT_IN_THE_FORM));
        if (!Answers.FILES.equals(question.type())) {
            throw new FileRefusedException("«" + question.label() + "» não leva ficheiros.");
        }
        String name = nameOf(filename);
        String problem = problemOf(content);
        if (problem != null) {
            throw new FileRefusedException("Não foi possível juntar «" + name + "»: " + problem + ".");
        }
        return Optional.of(pending.attach(procedure.id(), field, name, content, OffsetDateTime.now(clock)));
    }

    /**
     * The requester removes a file they attached to the request they started.
     *
     * @return false if the person started no request with this reference, or it has no such file
     * @throws AlreadySubmittedException if the request was submitted
     * @throws WaitException while the reviewer who returned it is undoing that (UC18)
     */
    @Transactional
    public boolean remove(String reference, UUID file, Person person) {
        return notSubmitted(reference, person)
                .map(procedure -> pending.remove(procedure.id(), file))
                .orElse(false);
    }

    // The request this person made, if they did: while they fill it in, or correct it once it came
    // back to them (UC20); refused while it is with the reviewers, or ended. While the reviewer
    // undoes the return, the requester waits, as a resubmission does.
    private Optional<Procedure> notSubmitted(String reference, Person person) {
        Optional<Procedure> found =
                procedures.findToChange(reference).filter(p -> p.requester().equals(person.id()));
        found.flatMap(p -> waits.forRequester(p.id())).ifPresent(who -> {
            throw new WaitException(who);
        });
        found.filter(p -> !Procedures.STARTED.equals(p.state()) && !Procedures.RETURNED.equals(p.state()))
                .ifPresent(p -> {
                    throw new AlreadySubmittedException(reference);
                });
        return found;
    }

    /** What is wrong with the file, as the requester reads it after its name, or null. */
    static String problemOf(byte[] content) {
        if (content.length == 0) {
            return "está vazio";
        }
        if (content.length > MOST_BYTES) {
            return "tem mais de 10 MB";
        }
        return isPdf(content) || isPng(content) || isJpeg(content) ? null : "não é PDF, JPG nem PNG";
    }

    // What each kind of file starts with, whatever its name says
    private static boolean isPdf(byte[] content) {
        return startsWith(content, '%', 'P', 'D', 'F', '-');
    }

    private static boolean isPng(byte[] content) {
        return startsWith(content, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A);
    }

    private static boolean isJpeg(byte[] content) {
        return startsWith(content, 0xFF, 0xD8, 0xFF);
    }

    private static boolean startsWith(byte[] content, int... start) {
        if (content.length < start.length) {
            return false;
        }
        for (int k = 0; k < start.length; k++) {
            if ((content[k] & 0xFF) != start[k]) {
                return false;
            }
        }
        return true;
    }

    /**
     * The file's name as the request keeps it: without the folders some browsers send, nor control
     * characters, and at most 255 characters, keeping its extension.
     */
    static String nameOf(String given) {
        String name = given == null ? "" : given;
        name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1)
                .replaceAll("\\p{Cntrl}", "")
                .strip();
        if (name.isEmpty()) {
            return "ficheiro";
        }
        if (name.length() <= LONGEST_NAME) {
            return name;
        }
        int dot = name.lastIndexOf('.');
        String extension = dot > 0 && name.length() - dot <= 10 ? name.substring(dot) : "";
        return name.substring(0, LONGEST_NAME - extension.length()) + extension;
    }
}
