package io.github.defiro.engine.internal;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One version of a request's data (UC13's engine.request_data): version 1 when it is submitted, one
 * more each time it is corrected and sent again. The answers are kept by the field's id in the
 * specification, with typed values (dates and times as ISO 8601); their labels come from the
 * procedure's own copy of the specification. The requester is kept as they were at that
 * submission (the «Requerente» section).
 */
public record RequestData(int version, Requester requester, Map<String, Object> answers) {

    public RequestData {
        // An answer left empty is kept, as null
        answers = Collections.unmodifiableMap(new LinkedHashMap<>(answers));
    }

    public record Requester(String name, String jobTitle, String unit, String manager) {}
}
