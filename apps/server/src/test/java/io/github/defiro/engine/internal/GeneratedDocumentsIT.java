package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.internal.GeneratedDocuments.Document;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class GeneratedDocumentsIT {

    @Autowired
    GeneratedDocuments documents;

    @Autowired
    JdbcClient jdbc;

    final byte[] pdf = "%PDF-1.7 ordem de reembolso".getBytes(StandardCharsets.UTF_8);

    UUID procedure;

    @BeforeEach
    void aProcedureIsRunning() {
        procedure = UUID.randomUUID();
        jdbc.sql("""
                        insert into engine.procedure
                            (id, draft, version, specification, reference, current_step, requester)
                        values (:id, :draft, 1, cast(:specification as jsonb), :reference, 'pedido', :requester)""")
                .param("id", procedure)
                .param("draft", UUID.randomUUID())
                .param("specification", ProcedureTablesIT.SPECIFICATION)
                .param("reference", "IT-" + procedure.toString().substring(0, 8))
                .param("requester", UUID.randomUUID())
                .update();
    }

    @Test
    void storesTheDocumentAndItsBytes() {
        documents.store(procedure, "ordem_reembolso_AC-2026-0098.pdf", "application/pdf", pdf);

        Document found = documents.of(procedure).orElseThrow();
        assertThat(found.procedure()).isEqualTo(procedure);
        assertThat(found.filename()).isEqualTo("ordem_reembolso_AC-2026-0098.pdf");
        assertThat(found.mediaType()).isEqualTo("application/pdf");
        assertThat(found.sha256()).isEqualTo(Digests.sha256(pdf));
        assertThat(documents.content(found)).isEqualTo(pdf);
    }

    @Test
    void aProcedureHasOneDocument() {
        documents.store(procedure, "ordem_reembolso_AC-2026-0098.pdf", "application/pdf", pdf);

        assertThatThrownBy(() -> documents.store(procedure, "outra.pdf", "application/pdf", pdf))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void noDocumentYet() {
        assertThat(documents.of(UUID.randomUUID())).isEmpty();
    }
}
