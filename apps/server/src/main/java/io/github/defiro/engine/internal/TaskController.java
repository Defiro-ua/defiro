package io.github.defiro.engine.internal;

import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * The reviewer's decisions, on the task they opened: a decision is about one step, so someone who
 * comes late is told who decided it, and never decides the next step by mistake.
 */
@RestController
@RequestMapping("/api/engine/tasks/{id}")
class TaskController {

    private final Decisions decisions;
    private final Closings closings;
    private final OrganizationPeople people;
    private final StepFiles stepFiles;

    TaskController(Decisions decisions, Closings closings, OrganizationPeople people, StepFiles stepFiles) {
        this.decisions = decisions;
        this.closings = closings;
        this.people = people;
        this.stepFiles = stepFiles;
    }

    /** «Rever» in the inbox: the candidate takes the task, so nobody else reviews it meanwhile. */
    @PostMapping("/take")
    ResponseEntity<Decisions.Taken> take(@PathVariable UUID id, Principal principal) {
        return ResponseEntity.of(decisions.take(id, people.signedIn(principal)));
    }

    /** «Libertar a tarefa»: back to every candidate. */
    @PostMapping("/release")
    ResponseEntity<Decisions.Taken> release(@PathVariable UUID id, Principal principal) {
        return ResponseEntity.of(decisions.release(id, people.signedIn(principal)));
    }

    /** The answers to the step's own questions, by the question's id (#102). */
    record Approval(Map<String, Object> answers) {}

    /** «Aprovar» on a step with no questions, as before #102: no body. */
    @PostMapping(path = "/approve", consumes = "!" + MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Decisions.Decided> approve(@PathVariable UUID id, Principal principal) {
        return ResponseEntity.of(decisions.approve(id, Map.of(), people.signedIn(principal)));
    }

    /**
     * «Aprovar», with the answers to the step's questions, as the web app sends it. With no body, as
     * the web app before #102 sends it with the same header, it has no answers.
     */
    @PostMapping(path = "/approve", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Decisions.Decided> approve(
            @PathVariable UUID id, @RequestBody(required = false) Approval approval, Principal principal) {
        Map<String, Object> answers = approval == null || approval.answers() == null ? Map.of() : approval.answers();
        return ResponseEntity.of(decisions.approve(id, answers, people.signedIn(principal)));
    }

    /** What the reviewer typed in the step's questions, kept as her draft while she works (#102). */
    @PutMapping("/answers")
    ResponseEntity<Void> keep(@PathVariable UUID id, @RequestBody Approval draft, Principal principal) {
        Map<String, Object> answers = draft.answers() == null ? Map.of() : draft.answers();
        return decisions.keepAnswers(id, answers, people.signedIn(principal))
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    /** Why the reviewer returns or rejects the request: reasons of the step, and what they write. */
    record Why(List<String> reasons, String message) {}

    @PostMapping("/return")
    ResponseEntity<Decisions.Decided> sendBack(@PathVariable UUID id, @RequestBody Why why, Principal principal) {
        return ResponseEntity.of(decisions.sendBack(id, why.reasons(), why.message(), people.signedIn(principal)));
    }

    @PostMapping("/reject")
    ResponseEntity<Decisions.Decided> reject(@PathVariable UUID id, @RequestBody Why why, Principal principal) {
        return ResponseEntity.of(decisions.reject(id, why.reasons(), why.message(), people.signedIn(principal)));
    }

    /** Whether whoever closes accepts the certificate's dates as they are. With no body, they do not. */
    record Closing(boolean datesAccepted) {}

    /** «Validar e fechar» (UC22): closes the procedure, and its reimbursement order is generated. */
    @PostMapping("/close")
    ResponseEntity<Closings.Closed> close(
            @PathVariable UUID id,
            @RequestBody(required = false) Closing closing,
            Principal principal) {
        boolean datesAccepted = closing != null && closing.datesAccepted();
        return ResponseEntity.of(closings.close(id, datesAccepted, people.signedIn(principal)));
    }

    @PostMapping("/undo")
    ResponseEntity<Decisions.Undone> undo(@PathVariable UUID id, Principal principal) {
        return ResponseEntity.of(decisions.undo(id, people.signedIn(principal)));
    }

    /**
     * 422: the reasons, the message, a workflow with no such transition, a closing of a step that is
     * no final validation, or dates not accepted. The web app shows its own texts.
     */
    @ExceptionHandler({InvalidDecisionException.class, NoTransitionException.class, DatesNotAcceptedException.class})
    ProblemDetail invalid(RuntimeException invalid) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, invalid.getMessage());
    }

    /**
     * 201 with the file attached in the files question with the id {@code field} of the step (#102);
     * 404 for a task this person does not have open.
     */
    @PostMapping(path = "/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<StepFiles.StepFile> attach(
            @PathVariable UUID id, @RequestParam String field, @RequestParam MultipartFile file, Principal principal)
            throws IOException {
        return stepFiles
                .attach(id, field, file.getOriginalFilename(), file.getBytes(), people.signedIn(principal))
                .map(attached -> ResponseEntity.status(HttpStatus.CREATED).body(attached))
                .orElse(ResponseEntity.notFound().build());
    }

    /** 204 once removed from her draft; 404 for a task she does not have open, or a file it does not have. */
    @DeleteMapping("/files/{file}")
    ResponseEntity<Void> remove(@PathVariable UUID id, @PathVariable UUID file, Principal principal) {
        return stepFiles.remove(id, file, people.signedIn(principal))
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    /** 422, with the reason the reviewer reads, as UC15 gives it. */
    @ExceptionHandler
    ProblemDetail refused(FileRefusedException refused) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, refused.getMessage());
    }

    /** 422, with what is wrong with each of the step's questions, by its id, as for a submission. */
    @ExceptionHandler
    ProblemDetail invalid(InvalidAnswersException invalid) {
        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, invalid.getMessage());
        problem.setProperty("fields", invalid.fields());
        return problem;
    }

    /** 409, with the text the reviewer is shown. */
    @ExceptionHandler({
        AlreadyDecidedException.class,
        ClosedForGoodException.class,
        NoLongerUndoableException.class,
        TakenByOtherException.class,
        WaitException.class,
        NobodyToHandleException.class
    })
    ProblemDetail tooLate(RuntimeException late) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, late.getMessage());
    }

    /** 503: the final document could not be generated or stored; nothing changed, and it may be tried again. */
    @ExceptionHandler(ClosingFailedException.class)
    ProblemDetail failed(ClosingFailedException failed) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE, failed.getMessage());
    }
}
