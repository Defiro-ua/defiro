package io.github.defiro.engine.internal;

/** The step before was undone, and who undid it is changing it: whoever comes after waits. */
class WaitException extends RuntimeException {

    WaitException(String who) {
        super("Aguarde um momento, " + who + ", está a alterar o passo anterior.");
    }
}
