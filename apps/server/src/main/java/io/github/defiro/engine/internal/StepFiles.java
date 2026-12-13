package io.github.defiro.engine.internal;

import io.github.defiro.engine.internal.Files.StoredFile;
import io.github.defiro.engine.internal.Tasks.Task;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.StepSpecification;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The files a reviewer attaches in a «Ficheiros» question of her step (UC17, #102), in
 * engine.step_file: as her answers are (StepAnswers), her draft while she works, then her approval's,
 * and her draft again if she undoes it. The checks are UC15's (Attachments): a PDF, JPG or PNG of up
 * to 10 MB.
 */
@Component
class StepFiles {

    private final JdbcClient jdbc;
    private final FileStore store;
    private final Tasks tasks;
    private final Procedures procedures;
    private final Workflows workflows;
    private final Clock clock;

    StepFiles(JdbcClient jdbc, FileStore store, Tasks tasks, Procedures procedures, Workflows workflows, Clock clock) {
        this.jdbc = jdbc;
        this.store = store;
        this.tasks = tasks;
        this.procedures = procedures;
        this.workflows = workflows;
        this.clock = clock;
    }

    /** A file of a step's question, by the question's id. */
    record StepFile(UUID id, String step, String field, String filename) {}

    /**
     * The reviewer attaches a file in a files question of her step, while she has its task.
     *
     * @return the file, or empty if there is no such task, or she does not have it open
     * @throws FileRefusedException if the question takes no files, or the file is not a PDF, JPG or
     *     PNG of up to 10 MB
     */
    @Transactional
    Optional<StepFile> attach(UUID id, String field, String filename, byte[] content, Person person) {
        Optional<Task> found = stillHers(id, person) ? tasks.find(id) : Optional.empty();
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Task task = found.get();
        StepSpecification step =
                Workflows.step(workflows.of(procedures.find(task.procedure()).orElseThrow()), task.step());
        FieldSpecification question = step.fields().stream()
                .filter(candidate -> candidate.id().equals(field))
                .findFirst()
                .orElseThrow(() -> new FileRefusedException(Answers.NOT_IN_THE_FORM));
        if (!Answers.FILES.equals(question.type())) {
            throw new FileRefusedException("«" + question.label() + "» não leva ficheiros.");
        }
        String name = Attachments.nameOf(filename);
        String problem = Attachments.problemOf(content);
        if (problem != null) {
            throw new FileRefusedException("Não foi possível juntar «" + name + "»: " + problem + ".");
        }
        StepFile file = new StepFile(UUID.randomUUID(), step.id(), field, name);
        String key = Files.storageKey(file.id());
        jdbc.sql("""
                        insert into engine.step_file
                            (id, procedure, step, author, field, filename, storage_key, sha256, attached_at)
                        values (:id, :procedure, :step, :person, :field, :filename, :key, :sha256, :at)""")
                .param("id", file.id())
                .param("procedure", task.procedure())
                .param("step", step.id())
                .param("person", person.id())
                .param("field", field)
                .param("filename", name)
                .param("key", key)
                .param("sha256", Files.sha256(content))
                .param("at", OffsetDateTime.now(clock))
                .update();
        store.put(key, content);
        return Optional.of(file);
    }

    /** Removes a file of the reviewer's draft, bytes included; false if her draft has no such file. */
    @Transactional
    boolean remove(UUID id, UUID file, Person person) {
        Optional<Task> found = tasks.find(id).filter(task -> isHers(task, person));
        if (found.isEmpty()) {
            return false;
        }
        int removed = jdbc.sql("""
                        delete from engine.step_file
                        where id = :file and procedure = :procedure and author = :person and task is null""")
                .param("file", file)
                .param("procedure", found.get().procedure())
                .param("person", person.id())
                .update();
        if (removed == 0) {
            return false;
        }
        store.delete(Files.storageKey(file));
        return true;
    }

    /** The ids of the files of the reviewer's draft for this step, by question, as Answers takes them. */
    Map<String, List<UUID>> draftByField(UUID procedure, String step, UUID person) {
        Map<String, List<UUID>> byField = new LinkedHashMap<>();
        draftOf(procedure, step, person)
                .forEach(file -> byField.computeIfAbsent(file.field(), field -> new ArrayList<>())
                        .add(file.id()));
        return byField;
    }

    /** The files of the reviewer's draft for this step, in the order she attached them. */
    List<StepFile> draftOf(UUID procedure, String step, UUID person) {
        return jdbc.sql("""
                        select id, step, field, filename from engine.step_file
                        where procedure = :procedure and step = :step and author = :person and task is null
                        order by attached_at, filename""")
                .param("procedure", procedure)
                .param("step", step)
                .param("person", person)
                .query(StepFiles::stepFile)
                .list();
    }

    /**
     * The files of her draft go with her approval. Those another reviewer left in a draft of the step
     * go, bytes included: the approval is newer than them, as for the answers.
     */
    void approve(UUID procedure, String step, UUID task, UUID person) {
        jdbc.sql("""
                        update engine.step_file set task = :task
                        where procedure = :procedure and step = :step and author = :person and task is null""")
                .param("task", task)
                .param("procedure", procedure)
                .param("step", step)
                .param("person", person)
                .update();
        jdbc.sql("""
                        delete from engine.step_file
                        where procedure = :procedure and step = :step and task is null
                        returning id""")
                .param("procedure", procedure)
                .param("step", step)
                .query(UUID.class)
                .list()
                .forEach(file -> store.delete(Files.storageKey(file)));
    }

    /**
     * The step is reached again and she has no draft for it: she starts from the files of its last
     * approval, as from its answers (Pedro, 2026-12-13). They are copied into her draft, so she may
     * remove them without changing what that approval attached.
     */
    void fromLastApproval(UUID procedure, String step, UUID person) {
        record Copied(UUID from, String field, String filename, String sha256, OffsetDateTime at) {}
        List<Copied> files = jdbc.sql("""
                        select f.id, f.field, f.filename, f.sha256, f.attached_at
                        from engine.step_file f
                        where f.task = (select t.id from engine.task t
                                        where t.procedure = :procedure and t.step = :step and t.outcome = 'approved'
                                        order by t.completed_at desc limit 1)""")
                .param("procedure", procedure)
                .param("step", step)
                .query((row, n) -> new Copied(
                        row.getObject("id", UUID.class),
                        row.getString("field"),
                        row.getString("filename"),
                        row.getString("sha256"),
                        row.getObject("attached_at", OffsetDateTime.class)))
                .list();
        for (Copied file : files) {
            UUID id = UUID.randomUUID();
            String key = Files.storageKey(id);
            jdbc.sql("""
                            insert into engine.step_file
                                (id, procedure, step, author, field, filename, storage_key, sha256, attached_at)
                            values (:id, :procedure, :step, :person, :field, :filename, :key, :sha256, :at)""")
                    .param("id", id)
                    .param("procedure", procedure)
                    .param("step", step)
                    .param("person", person)
                    .param("field", file.field())
                    .param("filename", file.filename())
                    .param("key", key)
                    .param("sha256", file.sha256())
                    .param("at", file.at())
                    .update();
            store.put(
                    key,
                    store.get(Files.storageKey(file.from()))
                            .orElseThrow(() -> new IllegalStateException(
                                    "The File store has no bytes for the file " + file.from())));
        }
    }

    /** The approval is undone: its files are its reviewer's draft again. */
    void backToDraft(UUID task) {
        jdbc.sql("update engine.step_file set task = null where task = :task")
                .param("task", task)
                .update();
    }

    /** The files of this approval, in the order they were attached. */
    List<StepFile> of(UUID task) {
        return jdbc.sql("""
                        select id, step, field, filename from engine.step_file
                        where task = :task order by attached_at, filename""").param("task", task).query(StepFiles::stepFile).list();
    }

    /**
     * A file of the request's steps the person may open: one of an approval still standing, if she
     * sees the steps' answers, or one of her own draft.
     */
    Optional<StoredFile> find(UUID procedure, UUID file, UUID person, boolean seesAnswers) {
        return jdbc.sql("""
                        select f.id, f.procedure, f.filename, f.sha256
                        from engine.step_file f
                        left join engine.task t on t.id = f.task
                        where f.id = :file and f.procedure = :procedure
                          and ((f.task is null and f.author = :person)
                               or (:seesAnswers and t.outcome = 'approved'))""")
                .param("file", file)
                .param("procedure", procedure)
                .param("person", person)
                .param("seesAnswers", seesAnswers)
                // Not a file of a version of the request: it has none
                .query((row, n) -> new StoredFile(
                        row.getObject("id", UUID.class),
                        row.getObject("procedure", UUID.class),
                        0,
                        row.getString("filename"),
                        row.getString("sha256")))
                .optional();
    }

    // As isHers, with the task's row locked until the file is in: an approval at the same time waits
    // for the file and takes it with her draft, or comes first and the file is refused
    private boolean stillHers(UUID task, Person person) {
        return jdbc.sql("""
                        select true from engine.task
                        where id = :task and completed_at is null and taken_by = :person
                        for share""")
                .param("task", task)
                .param("person", person.id())
                .query(Boolean.class)
                .optional()
                .isPresent();
    }

    // Only who took the open task attaches in it
    private static boolean isHers(Task task, Person person) {
        return task.isOpen() && person.id().equals(task.takenBy());
    }

    private static StepFile stepFile(ResultSet row, int n) throws SQLException {
        return new StepFile(
                row.getObject("id", UUID.class),
                row.getString("step"),
                row.getString("field"),
                row.getString("filename"));
    }
}
