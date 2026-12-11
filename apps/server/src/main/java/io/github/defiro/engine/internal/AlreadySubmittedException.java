package io.github.defiro.engine.internal;

/** A request that was already submitted is not submitted again: UC20 corrects and resubmits it. */
class AlreadySubmittedException extends RuntimeException {

    AlreadySubmittedException(String reference) {
        super("O pedido " + reference + " já foi submetido.");
    }
}
