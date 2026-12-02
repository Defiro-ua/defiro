package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.PendingFiles.PendingFile;
import io.github.defiro.identity.Person;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.ClaimAccessor;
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

    AttachmentController(Attachments attachments) {
        this.attachments = attachments;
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
            @AuthenticationPrincipal ClaimAccessor user)
            throws IOException {
        return attachments
                .attach(reference, field, file.getOriginalFilename(), file.getBytes(), Person.of(user))
                .map(attached -> ResponseEntity.status(HttpStatus.CREATED).body(attached))
                .orElse(ResponseEntity.notFound().build());
    }

    /** 204 once removed; 404 for a request this person did not start, or a file it does not have. */
    @DeleteMapping("/{id}")
    ResponseEntity<Void> remove(
            @PathVariable String reference, @PathVariable UUID id, @AuthenticationPrincipal ClaimAccessor user) {
        return attachments.remove(reference, id, Person.of(user))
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

    /** 409: a submitted request keeps its files. */
    @ExceptionHandler
    ProblemDetail submitted(AlreadySubmittedException submitted) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, submitted.getMessage());
    }
}
