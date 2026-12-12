package io.github.defiro.engine.internal;

import com.fasterxml.jackson.annotation.JsonValue;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;

/**
 * The task inbox (UC27): what waits for a person. The open tasks they are a candidate for (UC13's
 * engine.task_candidate), the most urgent first, and their own requests returned to them to be
 * corrected (UC20), which open no task. Each task is due when its step's deadline ends (UC06), and is
 * overdue from the day after, by the app's clock.
 */
@Component
class Inbox {

    private final Tasks tasks;
    private final Procedures procedures;
    private final Requests requests;
    private final Decisions decisions;
    private final Clock clock;

    Inbox(Tasks tasks, Procedures procedures, Requests requests, Decisions decisions, Clock clock) {
        this.tasks = tasks;
        this.procedures = procedures;
        this.requests = requests;
        this.decisions = decisions;
        this.clock = clock;
    }

    /** What the person is to do: decide a task, or correct a request of theirs that was returned. */
    enum Kind {
        REVIEW,
        CORRECT;

        /** As the web app reads it: «review», «correct». */
        @JsonValue
        String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * A task waiting for this person: a request to review, or one of theirs to correct, with who
     * returned it («Rui Matos, Chefe de Divisão»), the reasons, and no task. The requester is as the request is now. If a
     * candidate took the task, the reviewer is who («Rui Matos, Chefe de Divisão») and mine says
     * whether it is this person.
     */
    record Item(
            UUID task,
            String reference,
            String requester,
            String requesterJobTitle,
            String workflow,
            String step,
            LocalDate dueOn,
            boolean overdue,
            Kind kind,
            List<String> reasons,
            String returnedBy,
            String reviewer,
            boolean mine) {}

    /**
     * The tasks to review, the most urgent first, by due date, then those with no due date, the
     * oldest first; and after them the requests to correct, the oldest first.
     */
    List<Item> of(Person person) {
        UUID me = person.id();
        LocalDate today = LocalDate.now(clock);
        Stream<Item> toReview = tasks.openFor(me).stream()
                .map(task -> new Item(
                        task.id(),
                        task.reference(),
                        task.requesterName(),
                        task.requesterJobTitle(),
                        task.workflow(),
                        task.stepName(),
                        task.dueOn(),
                        task.dueOn() != null && task.dueOn().isBefore(today),
                        Kind.REVIEW,
                        List.of(),
                        null,
                        task.takenBy() == null
                                ? null
                                : decisions.reviewer(task.id()).orElse(null),
                        me.equals(task.takenBy())));
        // The same requests UC20 lists to correct (Procedures.returnedTo), with who returned them and why
        Stream<Item> toCorrect = procedures.returnedTo(me).stream()
                .flatMap(procedure -> requests
                        .whyReturned(procedure)
                        .map(why -> {
                            RequestData.Requester requester =
                                    procedures.request(procedure.id()).requester();
                            return new Item(
                                    null,
                                    procedure.reference(),
                                    requester.name(),
                                    requester.jobTitle(),
                                    procedure.specification().name(),
                                    Workflows.request(procedure.specification()).name(),
                                    null,
                                    false,
                                    Kind.CORRECT,
                                    why.decision().reasons(),
                                    why.decision().by(),
                                    null,
                                    true);
                        })
                        .stream());
        return Stream.concat(toReview, toCorrect).toList();
    }
}
