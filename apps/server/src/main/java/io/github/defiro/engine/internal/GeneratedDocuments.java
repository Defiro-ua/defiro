package io.github.defiro.engine.internal;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The final document of a closed procedure: what it is in engine.generated_document, its bytes in
 * the {@link FileStore}. A procedure has at most one. UC22 generates it, and UC23 downloads it.
 *
 * <p>The document is generated with no transaction open, so it is kept in three steps: {@link
 * #reserve} a key in engine.pending_document, {@link #put} the bytes there, then {@link #record}
 * the document in the closing's own transaction. Bytes whose closing failed stay pending, and
 * {@link #sweep} deletes them.
 */
@Repository
class GeneratedDocuments {

    private final JdbcClient jdbc;
    private final FileStore store;

    GeneratedDocuments(JdbcClient jdbc, FileStore store) {
        this.jdbc = jdbc;
        this.store = store;
    }

    /** The final document of a procedure. */
    record Document(UUID procedure, String filename, String mediaType, String storageKey, String sha256) {}

    /** A new key in the File store for a document, pending until it is recorded. Committed at once. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    String reserve() {
        // Apart from the files' keys, which are their ids.
        String key = "generated/" + UUID.randomUUID();
        jdbc.sql("insert into engine.pending_document (storage_key) values (:key)")
                .param("key", key)
                .update();
        return key;
    }

    /** Keeps the bytes of a document by its reserved key. */
    void put(String key, byte[] content) {
        store.put(key, content);
    }

    /**
     * Records the document of the procedure, whose bytes are already kept by the reserved key, in
     * the caller's transaction, generated at the given instant (the closing's). A second one for the same procedure is a DuplicateKeyException.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    Document record(
            UUID procedure, String filename, String mediaType, String key, String sha256, OffsetDateTime generatedAt) {
        // Taking the reservation first: the sweep skips it while this transaction holds it, and if
        // the sweep took it first its bytes are gone.
        int reserved = jdbc.sql("delete from engine.pending_document where storage_key = :key")
                .param("key", key)
                .update();
        if (reserved == 0) {
            throw new IllegalStateException("The key " + key + " is not reserved for a document");
        }
        jdbc.sql("""
                        insert into engine.generated_document (procedure, filename, media_type, storage_key, sha256, generated_at)
                        values (:procedure, :filename, :mediaType, :key, :sha256, :generatedAt)""")
                .param("procedure", procedure)
                .param("filename", filename)
                .param("mediaType", mediaType)
                .param("key", key)
                .param("sha256", sha256)
                .param("generatedAt", generatedAt)
                .update();
        return new Document(procedure, filename, mediaType, key, sha256);
    }

    /**
     * Deletes the bytes of the documents still pending after the given time, which no closing
     * recorded, and their reservations. Returns how many.
     */
    @Transactional
    int sweep(Duration olderThan) {
        // Skipping the reservations a closing is recording right now.
        List<String> leftovers = jdbc.sql("""
                        select storage_key from engine.pending_document pending
                        where created_at < now() - cast(:olderThan as interval)
                          and not exists (select 1 from engine.generated_document generated
                                          where generated.storage_key = pending.storage_key)
                        for update skip locked""")
                .param("olderThan", olderThan.toMillis() + " milliseconds")
                .query(String.class)
                .list();
        for (String key : leftovers) {
            store.delete(key);
            jdbc.sql("delete from engine.pending_document where storage_key = :key")
                    .param("key", key)
                    .update();
        }
        return leftovers.size();
    }

    /** The document of the procedure, once it has one. */
    Optional<Document> of(UUID procedure) {
        return jdbc.sql("""
                        select procedure, filename, media_type, storage_key, sha256
                        from engine.generated_document where procedure = :procedure""")
                .param("procedure", procedure)
                .query((row, n) -> new Document(
                        row.getObject("procedure", UUID.class),
                        row.getString("filename"),
                        row.getString("media_type"),
                        row.getString("storage_key"),
                        row.getString("sha256")))
                .optional();
    }

    /** The bytes of the document, as they were generated. */
    byte[] content(Document document) {
        return store.get(document.storageKey())
                .orElseThrow(() -> new IllegalStateException(
                        "The File store has no bytes for the document of the procedure " + document.procedure()));
    }
}
