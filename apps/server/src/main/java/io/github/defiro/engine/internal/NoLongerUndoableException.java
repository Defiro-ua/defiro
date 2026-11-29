package io.github.defiro.engine.internal;

/**
 * Someone has decided after the decision, at this step, so it can no longer be undone: it is solved
 * outside Defiro, with a superior (Pedro, 2026-11-29).
 */
class NoLongerUndoableException extends RuntimeException {

    NoLongerUndoableException(String step) {
        super("Já não é possível desfazer: o pedido já foi tratado no passo «" + step
                + "». Comunique o caso a um superior.");
    }
}
