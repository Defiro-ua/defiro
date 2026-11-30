package io.github.defiro.engine.internal;

import io.github.defiro.identity.Person;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.ClaimAccessor;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The reviewer's decisions, on the task they opened: a decision is about one step, so someone who
 * comes late is told who decided it, and never decides the next step by mistake.
 */
@RestController
@RequestMapping("/api/engine/tasks/{id}")
class TaskController {

    private final Decisions decisions;
    private final Closings closings;

    TaskController(Decisions decisions, Closings closings) {
        this.decisions = decisions;
        this.closings = closings;
    }

    /** «Rever» in the inbox: the candidate takes the task, so nobody else reviews it meanwhile. */
    @PostMapping("/take")
    ResponseEntity<Decisions.Taken> take(@PathVariable UUID id, @AuthenticationPrincipal ClaimAccessor user) {
        return ResponseEntity.of(decisions.take(id, Person.of(user)));
    }

    /** «Libertar a tarefa»: back to every candidate. */
    @PostMapping("/release")
    ResponseEntity<Decisions.Taken> release(@PathVariable UUID id, @AuthenticationPrincipal ClaimAccessor user) {
        return ResponseEntity.of(decisions.release(id, Person.of(user)));
    }

    @PostMapping("/approve")
    ResponseEntity<Decisions.Decided> approve(@PathVariable UUID id, @AuthenticationPrincipal ClaimAccessor user) {
        return ResponseEntity.of(decisions.approve(id, Person.of(user)));
    }

    /** Why the reviewer returns or rejects the request: reasons of the step, and what they write. */
    record Why(List<String> reasons, String message) {}

    @PostMapping("/return")
    ResponseEntity<Decisions.Decided> sendBack(
            @PathVariable UUID id, @RequestBody Why why, @AuthenticationPrincipal ClaimAccessor user) {
        return ResponseEntity.of(decisions.sendBack(id, why.reasons(), why.message(), Person.of(user)));
    }

    @PostMapping("/reject")
    ResponseEntity<Decisions.Decided> reject(
            @PathVariable UUID id, @RequestBody Why why, @AuthenticationPrincipal ClaimAccessor user) {
        return ResponseEntity.of(decisions.reject(id, why.reasons(), why.message(), Person.of(user)));
    }

    /** Whether whoever closes accepts the certificate's dates as they are. With no body, they do not. */
    record Closing(boolean datesAccepted) {}

    /** «Validar e fechar» (UC22): closes the procedure, and its reimbursement order is generated. */
    @PostMapping("/close")
    ResponseEntity<Closings.Closed> close(
            @PathVariable UUID id,
            @RequestBody(required = false) Closing closing,
            @AuthenticationPrincipal ClaimAccessor user) {
        boolean datesAccepted = closing != null && closing.datesAccepted();
        return ResponseEntity.of(closings.close(id, datesAccepted, Person.of(user)));
    }

    @PostMapping("/undo")
    ResponseEntity<Decisions.Undone> undo(@PathVariable UUID id, @AuthenticationPrincipal ClaimAccessor user) {
        return ResponseEntity.of(decisions.undo(id, Person.of(user)));
    }

    /**
     * 422: the reasons, the message, a workflow with no such transition, a closing of a step that is
     * no final validation, or dates not accepted. The web app shows its own texts.
     */
    @ExceptionHandler({InvalidDecisionException.class, NoTransitionException.class, DatesNotAcceptedException.class})
    ProblemDetail invalid(RuntimeException invalid) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, invalid.getMessage());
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
