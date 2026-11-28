package io.github.defiro.engine.internal;

import io.github.defiro.identity.Person;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * TEMPORARY, for UC27 (Daniel): the least of the task inbox that UC17 needs, the open tasks a
 * person is a candidate for (UC13's engine.task_candidate). UC27 builds the real one, with deadlines, filters and the requests to
 * correct.
 */
@Component
class Inbox {

    private final Tasks tasks;
    private final Decisions decisions;

    Inbox(Tasks tasks, Decisions decisions) {
        this.tasks = tasks;
        this.decisions = decisions;
    }

    /**
     * A task waiting for this person. If a candidate took it, the reviewer is who («Rui Matos,
     * Chefe de Divisão») and mine says whether it is this person.
     */
    record Item(UUID task, String reference, String requester, String step, String reviewer, boolean mine) {}

    /** The open tasks the person was given, the oldest first. */
    List<Item> of(Person person) {
        UUID me = PersonIds.of(person);
        return tasks.openFor(me).stream()
                .map(task -> new Item(
                        task.id(),
                        task.reference(),
                        task.requesterName(),
                        task.stepName(),
                        task.takenBy() == null
                                ? null
                                : decisions.reviewer(task.id()).orElse(null),
                        me.equals(task.takenBy())))
                .toList();
    }
}
