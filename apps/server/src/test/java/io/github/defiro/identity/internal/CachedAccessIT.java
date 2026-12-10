package io.github.defiro.identity.internal;

import static io.github.defiro.TestPeople.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import io.github.defiro.FakeOidcProvider;
import io.github.defiro.TestPeople;
import io.github.defiro.TestcontainersConfiguration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

// As the server runs, with the cache of 60 seconds: the database is not read at every request, and a
// change counts once the cache forgets it (CurrentAccessIT, without the cache, tests each change).
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class CachedAccessIT {

    static final String PROTECTED = "/api/designer/step-types";

    @DynamicPropertySource
    static void signInThroughTheFakeProvider(DynamicPropertyRegistry registry) {
        FakeOidcProvider.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    AccessCache cache;

    TestPeople people;
    UUID ana;

    @BeforeEach
    void anaIsAWorkflowManager() {
        people = new TestPeople(jdbc);
        people.clear();
        ana = people.register("Ana Ferreira", "ana@cm.test");
        people.grant(ana, "WORKFLOW_MANAGER");
    }

    @Test
    void aWithdrawnRoleCountsUntilTheCacheForgetsIt() throws Exception {
        assertThat(status()).isEqualTo(200);
        people.revoke(ana, "WORKFLOW_MANAGER");

        assertThat(status()).as("within the minute").isEqualTo(200);
        cache.forget(ana);
        assertThat(status()).isEqualTo(403);
    }

    private int status() throws Exception {
        return mvc.perform(get(PROTECTED).with(signedInAs(ana)))
                .andReturn()
                .getResponse()
                .getStatus();
    }
}
