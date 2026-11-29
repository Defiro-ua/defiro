package io.github.defiro.engine.internal;

import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What could not be done, as UC13's history keeps it: a «failed» entry. The decision that failed
 * changes nothing, so it rolls back; the entry is written in a transaction of its own, so it stays.
 */
@Component
class Failures {

    static final String FAILED = "failed";

    private final AuditLog auditLog;

    Failures(AuditLog auditLog) {
        this.auditLog = auditLog;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(UUID actor, String role, UUID procedure, UUID task, Map<String, Object> details) {
        auditLog.append(actor, role, procedure, FAILED, task, details);
    }
}
