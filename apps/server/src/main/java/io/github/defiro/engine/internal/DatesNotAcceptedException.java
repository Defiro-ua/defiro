package io.github.defiro.engine.internal;

/** The certificate's dates do not match the trip, and whoever closes did not accept them as they are. */
class DatesNotAcceptedException extends RuntimeException {

    DatesNotAcceptedException() {
        super("Para fechar, confirme as datas ou devolva o pedido.");
    }
}
