package io.github.defiro.engine.internal;

/** The workflow does not say where this outcome of the step takes the request. */
class NoTransitionException extends RuntimeException {

    NoTransitionException(String step, String outcome) {
        super("The workflow has no transition for \"" + outcome + "\" at " + step);
    }
}
