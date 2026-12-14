package io.github.defiro.engine.internal;

/**
 * Nobody can handle the step the request would go to: its group has nobody, or there is no group by
 * that name (Pedro, 2026-11-29). As when a step fails in UC13, nothing changes, and the case is
 * solved outside Defiro, with a superior.
 */
class NobodyToHandleException extends RuntimeException {

    private final String step;
    private final String handledBy;

    NobodyToHandleException(String step, String handledBy) {
        super("Não é possível passar ao passo «" + step + "»: ninguém o pode tratar (" + handledBy
                + "). Comunique o caso a um superior.");
        this.step = step;
        this.handledBy = handledBy;
    }

    String step() {
        return step;
    }

    String handledBy() {
        return handledBy;
    }
}
