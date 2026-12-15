package io.github.defiro.engine.internal;

import java.security.Principal;
import java.util.List;
import java.util.Map;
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

/** A requester corrects the request that came back to them, and sends it again (UC20). */
@RestController
@RequestMapping("/api/engine")
class CorrectionController {

    /**
     * @param expectedVersion the version that was corrected, as the correction says it
     * @param answers by the field's id, as for a submission (UC13)
     */
    record Resubmission(Integer expectedVersion, Map<String, Object> answers) {}

    private final Corrections corrections;
    private final OrganizationPeople people;

    CorrectionController(Corrections corrections, OrganizationPeople people) {
        this.corrections = corrections;
        this.people = people;
    }

    /** The person's requests that came back to them to be corrected, for their inbox. */
    @GetMapping("/returned")
    List<Corrections.ReturnedRequest> returned(Principal principal) {
        return corrections.returnedTo(people.signedIn(principal));
    }

    /** The request to correct; 404 if it is not returned, or not this person's. */
    @GetMapping("/procedures/{reference}/correction")
    ResponseEntity<Corrections.Correction> correction(@PathVariable String reference, Principal principal) {
        return ResponseEntity.of(corrections.correction(reference, people.signedIn(principal)));
    }

    /** 200 with the version it now is and the step it went to; 404 for a request this person did not make. */
    @PostMapping("/procedures/{reference}/resubmission")
    ResponseEntity<Corrections.Resubmitted> resubmit(
            @PathVariable String reference, @RequestBody Resubmission resubmission, Principal principal) {
        Map<String, Object> answers = resubmission.answers() == null ? Map.of() : resubmission.answers();
        return ResponseEntity.of(
                corrections.resubmit(reference, resubmission.expectedVersion(), answers, people.signedIn(principal)));
    }

    /** 422, with what is wrong with each field, by the field's id, as for a submission. */
    @ExceptionHandler
    ProblemDetail invalid(InvalidAnswersException invalid) {
        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, invalid.getMessage());
        problem.setProperty("fields", invalid.fields());
        return problem;
    }

    /** 409, with the text the requester is shown. */
    @ExceptionHandler({
        NotReturnedException.class,
        OldCorrectionException.class,
        WaitException.class,
        NobodyToHandleException.class
    })
    ProblemDetail conflict(RuntimeException conflict) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, conflict.getMessage());
    }
}
