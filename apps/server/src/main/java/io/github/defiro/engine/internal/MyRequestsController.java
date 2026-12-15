package io.github.defiro.engine.internal;

import java.security.Principal;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** «Os meus pedidos» (UC23): the requests the person signed in has made. */
@RestController
class MyRequestsController {

    private final Procedures procedures;
    private final OrganizationPeople people;

    MyRequestsController(Procedures procedures, OrganizationPeople people) {
        this.procedures = procedures;
        this.people = people;
    }

    @GetMapping("/api/engine/my-requests")
    List<Procedures.Mine> myRequests(Principal principal) {
        return procedures.of(people.signedIn(principal).id());
    }
}
