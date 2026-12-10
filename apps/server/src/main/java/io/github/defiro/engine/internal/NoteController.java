package io.github.defiro.engine.internal;

import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The reviewer's note on a field of the request, on the task they took (UC19). */
@RestController
@RequestMapping("/api/engine/tasks/{task}/notes/{field}")
class NoteController {

    private final NoteEditor editor;
    private final OrganizationPeople people;

    NoteController(NoteEditor editor, OrganizationPeople people) {
        this.editor = editor;
        this.people = people;
    }

    record Text(String text) {}

    @PutMapping
    ResponseEntity<Notes.Note> put(
            @PathVariable UUID task, @PathVariable String field, @RequestBody Text body, Principal principal) {
        return ResponseEntity.of(editor.put(task, field, body.text(), people.signedIn(principal)));
    }

    @DeleteMapping
    ResponseEntity<Void> delete(@PathVariable UUID task, @PathVariable String field, Principal principal) {
        return editor.delete(task, field, people.signedIn(principal))
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    /** 409: the step before is being changed, with the text the reviewer is shown. */
    @ExceptionHandler
    ProblemDetail waiting(WaitException waiting) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, waiting.getMessage());
    }

    /** 422: empty, too long, or on no field of the request. The web app shows its own texts. */
    @ExceptionHandler
    ProblemDetail invalid(InvalidNoteException invalid) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, invalid.getMessage());
    }
}
