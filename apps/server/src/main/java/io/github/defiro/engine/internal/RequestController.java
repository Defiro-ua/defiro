package io.github.defiro.engine.internal;

import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A request, by its reference, and its files: only for the people who take part in it. */
@RestController
@RequestMapping("/api/engine/procedures/{reference}")
class RequestController {

    // The files a browser may show on defiro's own address. Anything else, such as HTML or SVG,
    // could run a script there with the reviewer's session, so it is only downloaded.
    private static final Set<MediaType> SHOWN =
            Set.of(MediaType.APPLICATION_PDF, MediaType.IMAGE_PNG, MediaType.IMAGE_JPEG, MediaType.IMAGE_GIF);

    private final Requests requests;
    private final OrganizationPeople people;

    RequestController(Requests requests, OrganizationPeople people) {
        this.requests = requests;
        this.people = people;
    }

    @GetMapping
    ResponseEntity<Requests.Request> request(@PathVariable String reference, Principal principal) {
        return ResponseEntity.of(requests.open(reference, people.signedIn(principal)));
    }

    /**
     * The file as it was attached: opened in the browser when it is a PDF or an image, downloaded
     * otherwise. Either way the browser runs nothing in it (Content-Security-Policy: sandbox).
     */
    @GetMapping("/files/{id}")
    ResponseEntity<byte[]> file(@PathVariable String reference, @PathVariable UUID id, Principal principal) {
        return requests.file(reference, id, people.signedIn(principal))
                .map(served -> {
                    String filename = served.file().filename();
                    Optional<MediaType> shown =
                            MediaTypeFactory.getMediaType(filename).filter(SHOWN::contains);
                    ContentDisposition disposition = (shown.isPresent()
                                    ? ContentDisposition.inline()
                                    : ContentDisposition.attachment())
                            .filename(filename, StandardCharsets.UTF_8)
                            .build();
                    return ResponseEntity.ok()
                            .contentType(shown.orElse(MediaType.APPLICATION_OCTET_STREAM))
                            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                            .header("Content-Security-Policy", "sandbox")
                            .body(served.content());
                })
                .orElse(ResponseEntity.notFound().build());
    }
}
