package io.github.defiro.engine.internal;

import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A requester's new request (UC13): «Novo pedido» lists the workflows they may start and starts
 * one, and «Submeter» on the form's last screen submits it.
 */
@RestController
@RequestMapping("/api/engine")
class NewRequestController {

    /** @param workflow the Designer's draft, which names the workflow across its versions */
    record Start(UUID workflow) {}

    /** @param answers by the field's id: text, numbers, true or false, dates and times as ISO 8601 */
    record Submission(Map<String, Object> answers) {}

    private final NewRequests newRequests;
    private final OrganizationPeople people;

    NewRequestController(NewRequests newRequests, OrganizationPeople people) {
        this.newRequests = newRequests;
        this.people = people;
    }

    /** The workflows the person may start, by name. */
    @GetMapping("/workflows")
    List<NewRequests.Startable> startable(Principal principal) {
        return newRequests.startable(people.signedIn(principal));
    }

    /** 201 with the reference and the requester's profile; 404 for a workflow never published. */
    @PostMapping("/procedures")
    ResponseEntity<NewRequests.Started> start(@RequestBody Start start, Principal principal) {
        return newRequests
                .start(start.workflow(), people.signedIn(principal))
                .map(started -> ResponseEntity.created(URI.create("/api/engine/procedures/" + started.reference()))
                        .body(started))
                .orElse(ResponseEntity.notFound().build());
    }

    /** The form of a request this person started; 404 once it is submitted, or for anyone else. */
    @GetMapping("/procedures/{reference}/form")
    ResponseEntity<NewRequests.Form> form(@PathVariable String reference, Principal principal) {
        return ResponseEntity.of(newRequests.form(reference, people.signedIn(principal)));
    }

    /** 200 with the step the request went to; 404 for a request this person did not start. */
    @PostMapping("/procedures/{reference}/submission")
    ResponseEntity<NewRequests.Submitted> submit(
            @PathVariable String reference, @RequestBody Submission submission, Principal principal) {
        Map<String, Object> answers = submission.answers() == null ? Map.of() : submission.answers();
        return ResponseEntity.of(newRequests.submit(reference, answers, people.signedIn(principal)));
    }

    /** 422, with what is wrong with each field, by the field's id, as the requester reads it. */
    @ExceptionHandler
    ProblemDetail invalid(InvalidAnswersException invalid) {
        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, invalid.getMessage());
        problem.setProperty("fields", invalid.fields());
        return problem;
    }

    /** 409, with the text the requester is shown. */
    @ExceptionHandler({AlreadySubmittedException.class, NobodyToHandleException.class})
    ProblemDetail conflict(RuntimeException conflict) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, conflict.getMessage());
    }
}
