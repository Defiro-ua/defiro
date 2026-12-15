package io.github.defiro.engine.internal;

import java.util.Map;

/** Answers a request cannot be submitted with: what is wrong with each field, by the field's id. */
class InvalidAnswersException extends RuntimeException {

    private final Map<String, String> fields;

    InvalidAnswersException(Map<String, String> fields) {
        super("Para continuar, corrija os campos assinalados.");
        this.fields = Map.copyOf(fields);
    }

    Map<String, String> fields() {
        return fields;
    }
}
