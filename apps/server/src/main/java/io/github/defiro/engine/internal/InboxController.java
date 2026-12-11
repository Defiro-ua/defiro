package io.github.defiro.engine.internal;

import java.security.Principal;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** TEMPORARY, for UC27 (Daniel): see {@link Inbox}. */
@RestController
class InboxController {

    private final Inbox inbox;
    private final OrganizationPeople people;

    InboxController(Inbox inbox, OrganizationPeople people) {
        this.inbox = inbox;
        this.people = people;
    }

    @GetMapping("/api/engine/inbox")
    List<Inbox.Item> inbox(Principal principal) {
        return inbox.of(people.signedIn(principal));
    }
}
