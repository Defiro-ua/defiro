package io.github.defiro.engine.internal;

/** A closed procedure is never opened again: its closing can't be undone (UC22). */
class ClosedForGoodException extends RuntimeException {

    ClosedForGoodException() {
        super("Um procedimento fechado não pode ser reaberto.");
    }
}
