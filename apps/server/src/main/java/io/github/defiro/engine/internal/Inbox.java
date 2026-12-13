package io.github.defiro.engine.internal;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonValue;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The inbox (UC27) starts with requests that cannot proceed until the requester corrects them
 * (UC20). Reviews follow in due date order, with undated tasks last (UC06).
 */
@Component
class Inbox {

    private final Tasks tasks;
    private final Procedures procedures;
    private final Clock clock;
    private final WorkingDays workingDays;

    Inbox(Tasks tasks, Procedures procedures, Clock clock, WorkingDays workingDays) {
        this.workingDays = workingDays;
        this.tasks = tasks;
        this.procedures = procedures;
        this.clock = clock;
    }

    enum DeadlineState {
        UPCOMING,
        SOON,
        TODAY,
        OVERDUE;

        static DeadlineState of(LocalDate due, LocalDate today, LocalDate soonThrough) {
            if (due == null) return null;
            if (due.isBefore(today)) return OVERDUE;
            if (due.equals(today)) return TODAY;
            return due.isAfter(soonThrough) ? UPCOMING : SOON;
        }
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
            DeadlineState deadlineState,
            Kind kind,
            List<String> reasons,
            String returnedBy,
            String reviewer,
            boolean mine) {
        @JsonProperty("overdue")
        boolean overdue() {
            return deadlineState == DeadlineState.OVERDUE;
        }
    }

    /** Each query orders its own rows. Keep the oldest outstanding returns ahead of all reviews. */
    List<Item> of(Person person) {
        UUID me = person.id();
        LocalDate today = LocalDate.now(clock);
        LocalDate soonThrough = workingDays.dueOn(today, 2);
        List<Item> items = new ArrayList<>();
        for (Procedures.ReturnedRequest request : procedures.returnedTo(me)) {
            items.add(new Item(
                    null,
                    request.reference(),
                    request.requester(),
                    request.requesterJobTitle(),
                    request.workflow(),
                    request.step(),
                    null,
                    null,
                    Kind.CORRECT,
                    request.reasons(),
                    request.by(),
                    null,
                    true));
        }
        for (Tasks.OpenTask task : tasks.openFor(me)) {
            items.add(new Item(
                    task.id(),
                    task.reference(),
                    task.requesterName(),
                    task.requesterJobTitle(),
                    task.workflow(),
                    task.stepName(),
                    task.dueOn(),
                    DeadlineState.of(task.dueOn(), today, soonThrough),
                    Kind.REVIEW,
                    List.of(),
                    null,
                    task.reviewer(),
                    me.equals(task.takenBy())));
        }
        return items;
    }
}
