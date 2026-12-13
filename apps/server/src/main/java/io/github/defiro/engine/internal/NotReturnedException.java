package io.github.defiro.engine.internal;

/** A request that is not waiting to be corrected: it was resubmitted already, or never returned (UC20). */
class NotReturnedException extends RuntimeException {

    NotReturnedException(String reference) {
        super("O pedido " + reference + " não está à espera de correção.");
    }
}
