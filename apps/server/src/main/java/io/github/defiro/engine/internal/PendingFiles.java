package io.github.defiro.engine.internal;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * The files a requester attached to a request they have not submitted yet (UC15), each in one of
 * the files fields of its form. When the request is submitted they become files of the version it
 * is submitted with ({@link Files}), keeping their ids.
 */
@Repository
class PendingFiles {

    private final JdbcClient jdbc;
    private final FileStore store;

    PendingFiles(JdbcClient jdbc, FileStore store) {
        this.jdbc = jdbc;
        this.store = store;
    }

    /** A file attached to a request not submitted yet, in the files field with this id. */
    record PendingFile(UUID id, String field, String filename, long size) {}

    @Transactional
    PendingFile attach(UUID procedure, String field, String filename, byte[] content, OffsetDateTime at) {
        PendingFile file = new PendingFile(UUID.randomUUID(), field, filename, content.length);
        String key = Files.storageKey(file.id());
        jdbc.sql("""
                        insert into engine.pending_file
                            (id, procedure, field, filename, storage_key, sha256, size, attached_at)
                        values (:id, :procedure, :field, :filename, :key, :sha256, :size, :at)""")
                .param("id", file.id())
                .param("procedure", procedure)
                .param("field", field)
                .param("filename", filename)
                .param("key", key)
                .param("sha256", Files.sha256(content))
                .param("size", file.size())
                .param("at", at)
                .update();
        store.put(key, content);
        return file;
    }

    /** The files attached to the request and not submitted yet, in the order they were attached. */
    List<PendingFile> of(UUID procedure) {
        return jdbc.sql("""
                        select id, field, filename, size from engine.pending_file
                        where procedure = :procedure order by attached_at, filename""")
                .param("procedure", procedure)
                .query(PendingFiles::pendingFile)
                .list();
    }

    /** The ids of the files attached in each files field, in the order they were attached. */
    Map<String, List<UUID>> byField(UUID procedure) {
        Map<String, List<UUID>> byField = new LinkedHashMap<>();
        of(procedure)
                .forEach(file -> byField.computeIfAbsent(file.field(), field -> new ArrayList<>())
                        .add(file.id()));
        return byField;
    }

    /** Removes a file attached to the request, bytes included; false if it has no such file. */
    @Transactional
    boolean remove(UUID procedure, UUID file) {
        int removed = jdbc.sql("delete from engine.pending_file where id = :id and procedure = :procedure")
                .param("id", file)
                .param("procedure", procedure)
                .update();
        if (removed == 0) {
            return false;
        }
        store.delete(Files.storageKey(file));
        return true;
    }

    /** The files attached to the request become files of the version it is submitted with. */
    @Transactional
    void submitted(UUID procedure, int version) {
        jdbc.sql("""
                        insert into engine.file (id, procedure, version, filename, storage_key, sha256)
                        select id, procedure, :version, filename, storage_key, sha256
                        from engine.pending_file where procedure = :procedure""").param("procedure", procedure).param("version", version).update();
        jdbc.sql("delete from engine.pending_file where procedure = :procedure")
                .param("procedure", procedure)
                .update();
    }

    private static PendingFile pendingFile(ResultSet row, int n) throws SQLException {
        return new PendingFile(
                row.getObject("id", UUID.class),
                row.getString("field"),
                row.getString("filename"),
                row.getLong("size"));
    }
}
