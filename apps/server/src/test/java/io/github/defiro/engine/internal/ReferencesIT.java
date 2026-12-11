package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.defiro.TestcontainersConfiguration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class ReferencesIT {

    @Autowired
    References references;

    // A code of its own, so other tests do not count with it
    final String code = "T" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();

    @Test
    void theFirstRequestOfTheYearIsNumberOne() {
        assertThat(references.next(code, 2026)).isEqualTo(code + "-2026-0001");
    }

    @Test
    void eachRequestIsTheNextNumber() {
        references.next(code, 2026);

        assertThat(references.next(code, 2026)).isEqualTo(code + "-2026-0002");
    }

    @Test
    void theNumberingStartsAgainEachYear() {
        references.next(code, 2026);
        references.next(code, 2026);

        assertThat(references.next(code, 2027)).isEqualTo(code + "-2027-0001");
    }

    @Test
    void eachWorkflowCountsItsOwnRequests() {
        references.next(code, 2026);

        assertThat(references.next(code + "X", 2026)).isEqualTo(code + "X-2026-0001");
    }

    @Test
    void requestsStartedAtTheSameTimeNeverGetTheSameNumber() {
        var started = IntStream.range(0, 20)
                .mapToObj(k -> CompletableFuture.supplyAsync(() -> references.next(code, 2026)))
                .toList();

        assertThat(started.stream().map(CompletableFuture::join))
                .doesNotHaveDuplicates()
                .hasSize(20)
                .contains(code + "-2026-0020");
    }
}
