package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.internal.Files.StoredFile;
import io.github.defiro.engine.internal.GeneratedDocuments.Document;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class GeneratedDocumentsIT {

    static final String FILENAME = "ordem_reembolso_AC-2026-0098.pdf";
    static final String PDF = "application/pdf";

    @Autowired
    GeneratedDocuments documents;

    @Autowired
    Files files;

    @Autowired
    FileStore store;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PlatformTransactionManager transactions;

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
    void aReservedKeyIsRecordedOnceAndNoLongerPending() {
        String key = documents.reserve();
        assertThat(key).startsWith("generated/");
        assertThat(pending(key)).isTrue();

        documents.put(key, pdf);
        Document recorded = record(procedure, key);

        assertThat(pending(key)).isFalse();
        Document found = documents.of(procedure).orElseThrow();
        assertThat(found).isEqualTo(recorded);
        assertThat(found.procedure()).isEqualTo(procedure);
        assertThat(found.filename()).isEqualTo(FILENAME);
        assertThat(found.mediaType()).isEqualTo(PDF);
        assertThat(found.storageKey()).isEqualTo(key);
        assertThat(found.sha256()).isEqualTo(Digests.sha256(pdf));
        assertThat(documents.content(found)).isEqualTo(pdf);
    }

    @Test
    void eachReservationHasItsOwnKey() {
        assertThat(documents.reserve()).isNotEqualTo(documents.reserve());
    }

    @Test
    void recordingTakesPartInTheCallersTransaction() {
        String key = documents.reserve();

        assertThatThrownBy(() ->
                        documents.record(procedure, FILENAME, PDF, key, Digests.sha256(pdf), OffsetDateTime.now()))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(documents.of(procedure)).isEmpty();
        assertThat(pending(key)).isTrue();
    }

    @Test
    void aSecondDocumentForTheProcedureIsRefused() {
        String first = documents.reserve();
        documents.put(first, pdf);
        record(procedure, first);

        String second = documents.reserve();
        documents.put(second, pdf);

        assertThatThrownBy(() -> record(procedure, second)).isInstanceOf(DuplicateKeyException.class);
        assertThat(documents.of(procedure).orElseThrow().storageKey()).isEqualTo(first);
        assertThat(pending(second)).isTrue();
    }

    @Test
    void aSweptKeyCannotBeRecorded() {
        String key = documents.reserve();
        documents.put(key, pdf);
        backdate(key, Duration.ofHours(2));
        documents.sweep(Duration.ofHours(1));

        assertThatThrownBy(() -> record(procedure, key)).hasMessageContaining("is not reserved");
        assertThat(documents.of(procedure)).isEmpty();
    }

    @Test
    void sweepRemovesLeftoversOlderThanTheLimit() {
        String key = documents.reserve();
        documents.put(key, pdf);
        backdate(key, Duration.ofHours(2));

        assertThat(documents.sweep(Duration.ofHours(1))).isEqualTo(1);

        assertThat(store.get(key)).isEmpty();
        assertThat(pending(key)).isFalse();
    }

    @Test
    void sweepRemovesAReservationWhoseBytesNeverArrived() {
        String key = documents.reserve();
        backdate(key, Duration.ofHours(2));

        assertThat(documents.sweep(Duration.ofHours(1))).isEqualTo(1);

        assertThat(pending(key)).isFalse();
    }

    @Test
    void sweepLeavesRecentLeftoversAndRecordedDocuments() {
        String recent = documents.reserve();
        documents.put(recent, pdf);
        backdate(recent, Duration.ofMinutes(30));

        String recorded = documents.reserve();
        documents.put(recorded, pdf);
        Document document = record(procedure, recorded);
        // A stale reservation left behind for a key that was recorded: the document keeps its bytes.
        jdbc.sql("insert into engine.pending_document (storage_key) values (:key)")
                .param("key", recorded)
                .update();
        backdate(recorded, Duration.ofHours(2));

        assertThat(documents.sweep(Duration.ofHours(1))).isZero();

        assertThat(store.get(recent)).contains(pdf);
        assertThat(pending(recent)).isTrue();
        assertThat(documents.of(procedure)).contains(document);
        assertThat(documents.content(document)).isEqualTo(pdf);
    }

    @Test
    void sweepNeverTouchesAnAttachment() {
        jdbc.sql("""
                        insert into engine.request_data (procedure, version, answers, requester)
                        values (:procedure, 1, '{}', cast(:requester as jsonb))""")
                .param("procedure", procedure)
                .param("requester", ProcedureTablesIT.REQUESTER)
                .update();
        byte[] ticket = "%PDF-1.7 bilhete".getBytes(StandardCharsets.UTF_8);
        StoredFile attached = files.store(procedure, 1, "bilhete_comboio.pdf", ticket);
        String key = jdbc.sql("select storage_key from engine.file where id = :id")
                .param("id", attached.id())
                .query(String.class)
                .single();

        documents.sweep(Duration.ZERO);

        assertThat(store.get(key)).contains(ticket);
        assertThat(files.content(attached)).isEqualTo(ticket);
    }

    @Test
    void noDocumentYet() {
        assertThat(documents.of(UUID.randomUUID())).isEmpty();
    }

    private Document record(UUID procedure, String key) {
        return new TransactionTemplate(transactions)
                .execute(status ->
                        documents.record(procedure, FILENAME, PDF, key, Digests.sha256(pdf), OffsetDateTime.now()));
    }

    private boolean pending(String key) {
        return jdbc.sql("select count(*) from engine.pending_document where storage_key = :key")
                        .param("key", key)
                        .query(Integer.class)
                        .single()
                > 0;
    }

    private void backdate(String key, Duration by) {
        jdbc.sql("""
                        update engine.pending_document set created_at = now() - cast(:by as interval)
                        where storage_key = :key""").param("by", by.toSeconds() + " seconds").param("key", key).update();
    }
}
