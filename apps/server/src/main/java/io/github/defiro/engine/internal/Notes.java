package io.github.defiro.engine.internal;

import io.github.defiro.identity.Person;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The reviewer's notes on the fields of a request (UC19), in engine.field_note: one per field and
 * task, about the version of the data the reviewer saw. A note is the reviewer's draft while they
 * work, and is sent once they decide. A note is on an answer (its field's id) or on a file («file:»
 * and its id); its label is the field's in the specification, or the file's name.
 *
 * <p>Only who took the open task writes in it, and each write is one statement that checks that,
 * as Tasks does: two writes at once never interleave a read and a write.
 */
@Repository
class Notes {

    /** The longest note, and the longest message of a decision. */
    static final int LONGEST = 1000;

    private static final String FILE = "file:";

    // A note with its label and who wrote it, as they were then; in the order the notes had when the
    // review step's document kept them as a JSON object
    private static final String NOTES = """
            select n.field, n.text, n.author_name, n.author_job_title,
                   coalesce((select f ->> 'label'
                             from engine.procedure p,
                                  jsonb_array_elements(p.specification -> 'steps' -> 0 -> 'fields') f
                             where p.id = n.procedure and f ->> 'id' = n.field),
                            (select file.filename from engine.file file where 'file:' || file.id = n.field),
                            n.field) as label
            from engine.field_note n
            where n.task = :task and n.sent = :sent
            order by length(n.field), n.field""";

    private final JdbcClient jdbc;

    Notes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A note on a field of the request. */
    record Note(String field, String label, String text) {}

    /** A note someone sent, with who they were: «Rui Matos, Chefe de Divisão». */
    record NoteFrom(String field, String label, String text, String author) {}

    /** The key of a note on a file. */
    static String fileField(UUID file) {
        return FILE + file;
    }

    /**
     * Writes the note, new or changed, about the request as it is now, if the person has the open
     * task. Gives false if they do not: someone else has it, nobody took it, or it was decided.
     */
    boolean put(UUID task, Person person, String field, String text) {
        return jdbc.sql("""
                                insert into engine.field_note
                                    (procedure, version, task, field, text, author, author_name, author_job_title)
                                select t.procedure,
                                       (select max(d.version) from engine.request_data d where d.procedure = t.procedure),
                                       t.id, :field, :text, :person, :name, :jobTitle
                                from engine.task t
                                where t.id = :task and t.completed_at is null and t.taken_by = :person
                                on conflict (task, field) do update
                                set text = excluded.text, version = excluded.version, updated_at = now()
                                where not engine.field_note.sent""")
                        .param("field", field)
                        .param("text", text)
                        .param("person", PersonIds.of(person))
                        .param("name", person.name())
                        .param("jobTitle", person.jobTitle())
                        .param("task", task)
                        .update()
                == 1;
    }

    /** Deletes the note, if the person has the open task and the note is there. */
    boolean delete(UUID task, Person person, String field) {
        return jdbc.sql("""
                                delete from engine.field_note n using engine.task t
                                where n.task = :task and n.field = :field and not n.sent
                                  and t.id = n.task and t.completed_at is null and t.taken_by = :person""")
                        .param("task", task)
                        .param("field", field)
                        .param("person", PersonIds.of(person))
                        .update()
                == 1;
    }

    /** The notes of the task still being written, by whoever has it. */
    List<Note> draftOf(UUID task) {
        return notes(task, false).stream()
                .map(note -> new Note(note.field(), note.label(), note.text()))
                .toList();
    }

    /** The notes sent with the decision on the task, with their author. */
    List<NoteFrom> sentWith(UUID task) {
        return notes(task, true);
    }

    /** The reviewer decided: the notes go with the decision. Gives how many there are. */
    int send(UUID task) {
        jdbc.sql("update engine.field_note set sent = true where task = :task and not sent")
                .param("task", task)
                .update();
        return jdbc.sql("select count(*) from engine.field_note where task = :task and sent")
                .param("task", task)
                .query(Integer.class)
                .single();
    }

    /** The decision was undone: the notes are a draft of the reviewer again. */
    void backToDraft(UUID task) {
        jdbc.sql("update engine.field_note set sent = false where task = :task and sent")
                .param("task", task)
                .update();
    }

    /** The reviewer released the task: notes never sent are discarded. */
    void discard(UUID task) {
        jdbc.sql("delete from engine.field_note where task = :task and not sent")
                .param("task", task)
                .update();
    }

    private List<NoteFrom> notes(UUID task, boolean sent) {
        return jdbc.sql(NOTES)
                .param("task", task)
                .param("sent", sent)
                .query((row, n) -> new NoteFrom(
                        row.getString("field"),
                        row.getString("label"),
                        row.getString("text"),
                        AuditLog.Entry.who(row.getString("author_name"), row.getString("author_job_title"))))
                .list();
    }
}
