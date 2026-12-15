package io.github.defiro.engine.internal;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * The files attached to procedures: what each one is in engine.file, its bytes in the
 * {@link FileStore}. Attaching files is UC15 (Dinis); UC17 needs to open them.
 */
@Repository
class Files {

    private final JdbcClient jdbc;
    private final FileStore store;

    Files(JdbcClient jdbc, FileStore store) {
        this.jdbc = jdbc;
        this.store = store;
    }

    /** A file attached to a procedure, with the version of the request's data it came with. */
    record StoredFile(UUID id, UUID procedure, int version, String filename, String sha256) {}

    @Transactional
    StoredFile store(UUID procedure, int version, String filename, byte[] content) {
        return store(UUID.randomUUID(), procedure, version, filename, content);
    }

    /** As {@link #store(UUID, int, String, byte[])}, with the file's id given, as answers may name it. */
    @Transactional
    StoredFile store(UUID id, UUID procedure, int version, String filename, byte[] content) {
        StoredFile file = new StoredFile(id, procedure, version, filename, Files.sha256(content));
        String key = storageKey(file.id());
        jdbc.sql("""
                        insert into engine.file (id, procedure, version, filename, storage_key, sha256)
                        values (:id, :procedure, :version, :filename, :key, :sha256)""")
                .param("id", file.id())
                .param("procedure", procedure)
                .param("version", version)
                .param("filename", filename)
                .param("key", key)
                .param("sha256", file.sha256())
                .update();
        store.put(key, content);
        return file;
    }

    Optional<StoredFile> find(UUID file) {
        return jdbc.sql("""
                        select id, procedure, version, filename, sha256
                        from engine.file where id = :id""").param("id", file).query(Files::storedFile).optional();
    }

    /** The files of a procedure, by name. */
    List<StoredFile> of(UUID procedure) {
        return jdbc.sql("""
                        select id, procedure, version, filename, sha256
                        from engine.file where procedure = :procedure order by filename""")
                .param("procedure", procedure)
                .query(Files::storedFile)
                .list();
    }

    private static StoredFile storedFile(ResultSet row, int n) throws SQLException {
        return new StoredFile(
                row.getObject("id", UUID.class),
                row.getObject("procedure", UUID.class),
                row.getInt("version"),
                row.getString("filename"),
                row.getString("sha256"));
    }

    /** The bytes of the file, as they were attached. */
    byte[] content(StoredFile file) {
        return store.get(storageKey(file.id()))
                .orElseThrow(() -> new IllegalStateException("The File store has no bytes for the file " + file.id()));
    }

    // Each file has its own key in the File store: its id.
    static String storageKey(UUID file) {
        return file.toString();
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
    }
}
