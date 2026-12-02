package io.github.defiro.engine.internal;

/** A file that cannot be attached to a request (UC15), with the reason the requester reads. */
class FileRefusedException extends RuntimeException {

    FileRefusedException(String reason) {
        super(reason);
    }
}
