package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.internal.Files.StoredFile;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class FilesIT {

    @Autowired
    Files files;

    @Autowired
    JdbcClient jdbc;

    final byte[] ticket = "%PDF-1.7 bilhete".getBytes(StandardCharsets.UTF_8);

    UUID procedure;

    @BeforeEach
    void aRequestWasSubmitted() {
        procedure = UUID.randomUUID();
        jdbc.sql("""
                        insert into engine.procedure (id, draft, version, specification, reference, current_step, requester)
                        values (:id, :draft, 1, cast(:specification as jsonb), :reference, 'pedido', :requester)""")
                .param("id", procedure)
                .param("draft", UUID.randomUUID())
                .param("specification", ProcedureTablesIT.SPECIFICATION)
                .param("reference", procedure.toString())
                .param("requester", UUID.randomUUID())
                .update();
        jdbc.sql("""
                        insert into engine.request_data (procedure, version, answers, requester)
                        values (:procedure, 1, '{}', cast(:requester as jsonb))""")
                .param("procedure", procedure)
                .param("requester", ProcedureTablesIT.REQUESTER)
                .update();
    }

    @Test
    void aStoredFileOpensWithTheBytesItWasAttachedWith() {
        StoredFile stored = files.store(procedure, 1, "bilhete_comboio.pdf", ticket);

        StoredFile found = files.find(stored.id()).orElseThrow();
        assertThat(found).isEqualTo(stored);
        assertThat(found.procedure()).isEqualTo(procedure);
        assertThat(found.filename()).isEqualTo("bilhete_comboio.pdf");
        assertThat(files.content(found)).isEqualTo(ticket);
    }

    @Test
    void aStoredFileKeepsTheSha256OfItsBytes() {
        StoredFile stored = files.store(procedure, 1, "bilhete_comboio.pdf", ticket);

        // printf '%PDF-1.7 bilhete' | sha256sum
        assertThat(stored.sha256()).isEqualTo("4b04e77a57fd8f2ed396a8e2da83f23b898d4d8a69ac56c0868311e7994e364a");
    }

    @Test
    void anUnknownFileIsNotFound() {
        assertThat(files.find(UUID.randomUUID())).isEmpty();
    }
}
