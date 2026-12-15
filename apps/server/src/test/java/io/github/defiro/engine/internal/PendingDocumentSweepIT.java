package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.defiro.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PendingDocumentSweepIT {

    @Autowired
    ApplicationContext context;

    @Test
    void theTimedSweepIsOffInTests() {
        assertThat(context.getBeanNamesForType(PendingDocumentSweep.class)).isEmpty();
    }
}
