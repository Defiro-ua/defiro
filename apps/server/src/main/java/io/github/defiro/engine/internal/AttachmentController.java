package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.PendingFiles.PendingFile;
import java.io.IOException;
import java.security.Principal;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

/** The files a requester attaches to the request they started, before submitting it (UC15). */
@RestController
@RequestMapping("/api/engine/procedures/{reference}/files")
class AttachmentController {

    private final Attachments attachments;
    private final OrganizationPeople people;

    AttachmentController(Attachments attachments, OrganizationPeople people) {
        this.attachments = attachments;
        this.people = people;
    }

    /**
     * 201 with the file attached, in the files field with the id {@code field}; 404 for a request
     * this person did not start.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<PendingFile> attach(
            @PathVariable String reference,
            @RequestParam String field,
            @RequestParam MultipartFile file,
            Principal principal)
            throws IOException {
        return attachments
                .attach(reference, field, file.getOriginalFilename(), file.getBytes(), people.signedIn(principal))
                .map(attached -> ResponseEntity.status(HttpStatus.CREATED).body(attached))
                .orElse(ResponseEntity.notFound().build());
    }

    /** 204 once removed; 404 for a request this person did not start, or a file it does not have. */
    @DeleteMapping("/{id}")
    ResponseEntity<Void> remove(@PathVariable String reference, @PathVariable UUID id, Principal principal) {
        return attachments.remove(reference, id, people.signedIn(principal))
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    /** 422, with the reason the requester reads. */
    @ExceptionHandler
    ProblemDetail refused(FileRefusedException refused) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_CONTENT, refused.getMessage());
    }

    /** 413: a file of more than 10 MB, which Spring stops before its name is known. */
    @ExceptionHandler
    ProblemDetail tooBig(MaxUploadSizeExceededException tooBig) {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.CONTENT_TOO_LARGE, "Não foi possível juntar o ficheiro: tem mais de 10 MB.");
    }

    /** 409: a submitted request keeps its files, and its requester waits while a return is undone. */
    @ExceptionHandler({AlreadySubmittedException.class, WaitException.class})
    ProblemDetail conflict(RuntimeException conflict) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, conflict.getMessage());
    }
}
