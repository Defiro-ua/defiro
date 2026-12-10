package io.github.defiro.engine.internal;

import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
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
    private final OrganizationPeople people;

    TaskController(Decisions decisions, OrganizationPeople people) {
        this.decisions = decisions;
        this.people = people;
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

    @PostMapping("/approve")
    ResponseEntity<Decisions.Decided> approve(@PathVariable UUID id, Principal principal) {
        return ResponseEntity.of(decisions.approve(id, people.signedIn(principal)));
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

    @PostMapping("/undo")
    ResponseEntity<Decisions.Undone> undo(@PathVariable UUID id, Principal principal) {
        return ResponseEntity.of(decisions.undo(id, people.signedIn(principal)));
    }

    /** 422: the reasons, the message, or a workflow with no such transition. The web app shows its own texts. */
    @ExceptionHandler({InvalidDecisionException.class, NoTransitionException.class})
    ProblemDetail invalid(RuntimeException invalid) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, invalid.getMessage());
    }

    /** 409, with the text the reviewer is shown. */
    @ExceptionHandler({
        AlreadyDecidedException.class,
        NoLongerUndoableException.class,
        TakenByOtherException.class,
        WaitException.class,
        NobodyToHandleException.class
    })
    ProblemDetail tooLate(RuntimeException late) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, late.getMessage());
    }
}
