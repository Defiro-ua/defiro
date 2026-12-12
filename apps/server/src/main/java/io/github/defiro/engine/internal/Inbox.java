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
 * The task inbox (UC27): what waits for a person. The open tasks they are a candidate for (UC13's
 * engine.task_candidate), the most urgent first, and their own requests returned to them to be
 * corrected (UC20), which open no task. Each task is due when its step's deadline ends (UC06), and is
 * overdue from the day after, by the app's clock.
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

    /** Dated reviews first, then the oldest returns, then undated reviews in creation order. */
    List<Item> of(Person person) {
        UUID me = person.id();
        LocalDate today = LocalDate.now(clock);
        LocalDate soonThrough = workingDays.dueOn(today, 2);
        List<Item> items = new ArrayList<>();
        List<Item> undated = new ArrayList<>();
        for (Tasks.OpenTask task : tasks.openFor(me)) {
            List<Item> destination = task.dueOn() == null ? undated : items;
            destination.add(new Item(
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
        items.addAll(undated);
        return items;
    }
}
