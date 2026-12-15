package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.internal.Files.StoredFile;
import io.github.defiro.engine.internal.PendingFiles.PendingFile;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class PendingFilesIT {

    @Autowired
    PendingFiles pending;

    @Autowired
    Files files;

    @Autowired
    JdbcClient jdbc;

    final byte[] certificate = "%PDF-1.7 certificado".getBytes(StandardCharsets.UTF_8);
    final byte[] ticket = "%PDF-1.7 bilhete".getBytes(StandardCharsets.UTF_8);
    final OffsetDateTime at = OffsetDateTime.of(2026, 11, 11, 9, 0, 0, 0, ZoneOffset.UTC);

    UUID procedure;

    @BeforeEach
    void aRequestWasStarted() {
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
    }

    @Test
    void anAttachedFileIsKeptInItsField() {
        PendingFile attached = pending.attach(procedure, "certificado", "certificado.pdf", certificate, at);

        assertThat(pending.of(procedure)).containsExactly(attached);
        assertThat(attached.size()).isEqualTo(certificate.length);
        assertThat(pending.byField(procedure)).containsEntry("certificado", List.of(attached.id()));
    }

    @Test
    void aRemovedFileIsGoneWithItsBytes() {
        PendingFile attached = pending.attach(procedure, "outros", "bilhete.pdf", ticket, at);

        assertThat(pending.remove(procedure, attached.id())).isTrue();

        assertThat(pending.of(procedure)).isEmpty();
        assertThat(jdbc.sql("select count(*) from engine.file_content where storage_key = :key")
                        .param("key", attached.id().toString())
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    void onlyAFileOfTheRequestCanBeRemovedFromIt() {
        PendingFile attached = pending.attach(procedure, "outros", "bilhete.pdf", ticket, at);

        assertThat(pending.remove(UUID.randomUUID(), attached.id())).isFalse();
        assertThat(pending.remove(procedure, UUID.randomUUID())).isFalse();
        assertThat(pending.of(procedure)).hasSize(1);
    }

    @Test
    void submittedFilesBecomeFilesOfTheVersionWithTheirIdsAndBytes() {
        PendingFile attached = pending.attach(procedure, "certificado", "certificado.pdf", certificate, at);
        jdbc.sql("""
                        insert into engine.request_data (procedure, version, answers, requester)
                        values (:procedure, 1, '{}', cast(:requester as jsonb))""")
                .param("procedure", procedure)
                .param("requester", ProcedureTablesIT.REQUESTER)
                .update();

        pending.submitted(procedure, 1);

        assertThat(pending.of(procedure)).isEmpty();
        StoredFile file = files.find(attached.id()).orElseThrow();
        assertThat(file.version()).isEqualTo(1);
        assertThat(file.filename()).isEqualTo("certificado.pdf");
        assertThat(files.content(file)).isEqualTo(certificate);
    }
}
