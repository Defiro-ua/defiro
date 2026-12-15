package io.github.defiro.engine.internal;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Every 15 minutes, deletes the bytes of the documents a closing stored but never recorded, once
 * they are an hour old: by then that closing has failed. See {@link GeneratedDocuments#sweep}.
 */
@Component
@ConditionalOnProperty(name = "defiro.engine.sweep.enabled", havingValue = "true", matchIfMissing = true)
class PendingDocumentSweep {

    static final Duration LEFTOVER_AFTER = Duration.ofHours(1);

    private static final Logger log = LoggerFactory.getLogger(PendingDocumentSweep.class);

    private final GeneratedDocuments documents;

    PendingDocumentSweep(GeneratedDocuments documents) {
        this.documents = documents;
    }

    @Scheduled(fixedDelayString = "PT15M")
    void sweep() {
        int swept = documents.sweep(LEFTOVER_AFTER);
        if (swept > 0) {
            log.info("Deleted {} generated documents that no closing recorded", swept);
        }
    }
}
