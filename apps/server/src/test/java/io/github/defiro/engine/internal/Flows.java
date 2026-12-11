package io.github.defiro.engine.internal;

import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.Transition;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** TEST ONLY. What the tests of the review stories share: a workflow's transitions, and races. */
public final class Flows {

    private Flows() {}

    /**
     * As the Designer gives them (WorkflowDraft): a submitted or approved request goes to the next
     * step, or ends after the last; a returned one goes back to the request; a rejected one ends.
     */
    public static List<Transition> asTheDesigner(List<StepSpecification> steps) {
        String request = steps.getFirst().id();
        List<Transition> transitions = new ArrayList<>();
        for (int k = 0; k < steps.size(); k++) {
            String from = steps.get(k).id();
            String next = k + 1 < steps.size() ? steps.get(k + 1).id() : null;
            transitions.add(new Transition(from, k == 0 ? "submitted" : "approved", next));
            if (k > 0) {
                transitions.add(new Transition(from, "returned", request));
                transitions.add(new Transition(from, "rejected", null));
            }
        }
        return transitions;
    }

    /** Runs the same action in two threads at once, and gives what each returned. */
    static List<Boolean> race(Callable<Boolean> action) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        Callable<Boolean> atOnce = () -> {
            start.await();
            return action.call();
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = pool.submit(atOnce);
            Future<Boolean> second = pool.submit(atOnce);
            start.countDown();
            return List.of(first.get(), second.get());
        } finally {
            pool.shutdown();
        }
    }
}
