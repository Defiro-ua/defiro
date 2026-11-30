package io.github.defiro.engine.internal;

/** The final document could not be generated or stored, or the closing could not be kept: nothing changed. */
class ClosingFailedException extends RuntimeException {

    ClosingFailedException(Throwable cause) {
        super("Não foi possível fechar o pedido. Tente outra vez daqui a pouco.", cause);
    }
}
