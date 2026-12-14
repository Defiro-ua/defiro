package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.Files.StoredFile;
import io.github.defiro.engine.internal.Procedures.Procedure;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The first time each reviewer opens a version of a request, or one of its files, kept in the audit
 * log for whoever audits it, as in a complaint (UC25, Bernardo). A view proves the request or the file
 * was opened, not that it was read; showing it in the browser or downloading it counts the same. Views
 * are not part of the history, and nobody reads them in the MVP. The requester's own views are not
 * kept.
 *
 * <p>Two openings at the same moment may both be kept: there is no unique index, and a rare duplicate
 * says nothing false.
 */
@Component
class Views {

    static final String VERSION = "version";
    static final String FILE = "file";

    private final AuditLog auditLog;

    Views(AuditLog auditLog) {
        this.auditLog = auditLog;
    }

    /** The person opened this version of the request, which they take part in. */
    void ofRequest(Procedure procedure, Person person, int version) {
        if (isRequester(procedure, person)
                || auditLog.has(procedure.id(), AuditLog.VIEWED, person.id(), VERSION, version)) {
            return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(VERSION, version);
        auditLog.append(person.id(), AuditLog.REVIEWER, procedure.id(), AuditLog.VIEWED, null, as(person, details));
    }

    /** The person opened this file of the request, which they take part in. */
    void ofFile(Procedure procedure, Person person, StoredFile file) {
        if (isRequester(procedure, person)
                || auditLog.has(procedure.id(), AuditLog.VIEWED_FILE, person.id(), FILE, file.id())) {
            return;
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(FILE, file.id().toString());
        details.put("filename", file.filename());
        auditLog.append(
                person.id(), AuditLog.REVIEWER, procedure.id(), AuditLog.VIEWED_FILE, null, as(person, details));
    }

    private static boolean isRequester(Procedure procedure, Person person) {
        return procedure.requester().equals(person.id());
    }

    // Their name and job title at the time, as every entry keeps them
    private static Map<String, Object> as(Person person, Map<String, Object> details) {
        details.put("name", person.name());
        details.put("jobTitle", person.jobTitle());
        return details;
    }
}
