package io.github.defiro.engine.internal;

/** The correction was opened on an earlier version: sending it would undo what was corrected since (UC20). */
class OldCorrectionException extends RuntimeException {

    OldCorrectionException(String reference, int version) {
        super("Esta página tem uma versão antiga do pedido " + reference + ". Recarregue-a para corrigir a versão "
                + version + ".");
    }
}
