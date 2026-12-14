package io.github.defiro.engine.internal;

import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The answers a reviewer gives to her step's own questions (UC17, #102), in engine.step_answers:
 * her draft while she works, for this request and this step, then the answers of her approval. A NIF
 * or an IBAN is stored encrypted, as the request's are (ProtectedFields, #91).
 *
 * <p>Only who took the open task writes her draft, in one statement that checks that, as Notes does.
 */
@Repository
class StepAnswers {

    private static final TypeReference<Map<String, Object>> ANSWERS = new TypeReference<>() {};
    private static final Set<String> HIDDEN = Set.of(Answers.NIF, Answers.IBAN, Answers.FILES);

    private final JdbcClient jdbc;
    private final JsonMapper json;
    private final ProtectedFields protectedFields;

    StepAnswers(JdbcClient jdbc, JsonMapper json, ProtectedFields protectedFields) {
        this.jdbc = jdbc;
        this.json = json;
        this.protectedFields = protectedFields;
    }

    /** Answers to a step's questions, by the question's id, and who gave them, as she was then. */
    record Given(UUID task, String step, Map<String, Object> answers, String author, OffsetDateTime at) {}

    /** An answer as people read it: its question's label and type say how to show the value. */
    record Shown(String label, String type, Object value) {

        /** The answer for who may not see a NIF or an IBAN in full (#109). */
        Shown masked() {
            return new Shown(label, type, ProtectedFields.masked(type, value));
        }
    }

    /**
     * The answers as the history keeps them, in the order of the step's questions: never a NIF nor an
     * IBAN, which the history must not hold, nor files, which are the request's files.
     */
    static List<Shown> shown(List<FieldSpecification> questions, Map<String, Object> answers) {
        return questions.stream()
                .filter(question -> !HIDDEN.contains(question.type()))
                .filter(question -> answers.get(question.id()) != null)
                .map(question -> new Shown(question.label(), question.type(), answers.get(question.id())))
                .toList();
    }

    /** All the answers, in the order of the step's questions, for who may see them on the request. */
    static List<Shown> all(List<FieldSpecification> questions, Map<String, Object> answers) {
        return questions.stream()
                .filter(question -> !Answers.FILES.equals(question.type()))
                .filter(question -> answers.get(question.id()) != null)
                .map(question -> new Shown(question.label(), question.type(), answers.get(question.id())))
                .toList();
    }

    /**
     * Keeps what the reviewer typed as her draft, if she has the open task: gives false if she does
     * not, because someone else has it, nobody took it, or it was decided.
     */
    boolean keep(UUID task, UUID procedure, StepSpecification step, Person person, Map<String, Object> answers) {
        return jdbc.sql("""
                                insert into engine.step_answers
                                    (procedure, step, author, author_name, author_job_title, answers)
                                select t.procedure, t.step, :person, :name, :jobTitle, cast(:answers as jsonb)
                                from engine.task t
                                where t.id = :task and t.completed_at is null and t.taken_by = :person
                                -- an approval at the same time waits for the draft, or comes first and refuses it
                                for share of t
                                on conflict (procedure, step, author) where task is null do update
                                set answers = excluded.answers, author_name = excluded.author_name,
                                    author_job_title = excluded.author_job_title, updated_at = now()""")
                        .param("task", task)
                        .param("person", person.id())
                        .param("name", person.name())
                        .param("jobTitle", person.jobTitle())
                        .param("answers", stored(procedure, step, draft(step.fields(), answers)))
                        .update()
                == 1;
    }

    // A draft is not checked as an approval is, but it keeps only answers to the step's questions, and
    // a NIF or an IBAN as text, which is what ProtectedFields encrypts, whatever the client sent
    private static Map<String, Object> draft(List<FieldSpecification> questions, Map<String, Object> answers) {
        Map<String, Object> draft = new LinkedHashMap<>();
        for (FieldSpecification question : questions) {
            Object answer = answers.get(question.id());
            if (answer == null || Answers.FILES.equals(question.type())) {
                continue;
            }
            boolean secret = Answers.NIF.equals(question.type()) || Answers.IBAN.equals(question.type());
            draft.put(question.id(), secret ? String.valueOf(answer) : answer);
        }
        return draft;
    }

    /**
     * The approval's answers, checked. The drafts of that step are no longer needed: hers, and any
     * another reviewer left there, which the approval is newer than.
     */
    void approve(UUID procedure, StepSpecification step, UUID task, Person person, Map<String, Object> answers) {
        jdbc.sql("delete from engine.step_answers where procedure = :procedure and step = :step and task is null")
                .param("procedure", procedure)
                .param("step", step.id())
                .update();
        jdbc.sql("""
                        insert into engine.step_answers
                            (procedure, step, author, author_name, author_job_title, answers, task)
                        values (:procedure, :step, :person, :name, :jobTitle, cast(:answers as jsonb), :task)""")
                .param("procedure", procedure)
                .param("step", step.id())
                .param("person", person.id())
                .param("name", person.name())
                .param("jobTitle", person.jobTitle())
                .param("answers", stored(procedure, step, answers))
                .param("task", task)
                .update();
    }

    /** The approval is undone: its answers are its reviewer's draft again, in place of any other. */
    void backToDraft(UUID task) {
        jdbc.sql("""
                        delete from engine.step_answers d
                        using engine.step_answers a
                        where a.task = :task and d.task is null
                          and d.procedure = a.procedure and d.step = a.step and d.author = a.author""").param("task", task).update();
        jdbc.sql("update engine.step_answers set task = null, updated_at = now() where task = :task")
                .param("task", task)
                .update();
    }

    /** The person's draft for this step of the request. */
    Optional<Map<String, Object>> draftOf(UUID procedure, StepSpecification step, UUID person) {
        return jdbc.sql("""
                        select answers from engine.step_answers
                        where procedure = :procedure and step = :step and author = :person and task is null""")
                .param("procedure", procedure)
                .param("step", step.id())
                .param("person", person)
                .query((row, n) -> protectedFields.opened(procedure, step.fields(), answers(row.getString("answers"))))
                .optional();
    }

    /**
     * The answers of the last approval of each step of the request, in the order they were given. An
     * approval undone has none: its answers went back to their author's draft.
     */
    List<Given> approved(UUID procedure, WorkflowSpecification specification) {
        return jdbc.sql("""
                        select distinct on (a.step) a.task, a.step, a.answers, a.author_name, a.author_job_title, t.completed_at
                        from engine.step_answers a
                        join engine.task t on t.id = a.task
                        where a.procedure = :procedure and t.outcome = 'approved'
                        order by a.step, t.completed_at desc""").param("procedure", procedure).query(this::given).list().stream()
                .map(given -> new Given(
                        given.task(),
                        given.step(),
                        protectedFields.opened(
                                procedure,
                                Workflows.step(specification, given.step()).fields(),
                                given.answers()),
                        given.author(),
                        given.at()))
                .sorted(Comparator.comparing(Given::at))
                .toList();
    }

    // As engine.step_answers keeps them: a NIF or an IBAN encrypted
    private String stored(UUID procedure, StepSpecification step, Map<String, Object> answers) {
        return json.writeValueAsString(protectedFields.sealed(procedure, step.fields(), answers));
    }

    private Given given(ResultSet row, int n) throws SQLException {
        String jobTitle = row.getString("author_job_title");
        String author = row.getString("author_name") + (jobTitle == null ? "" : ", " + jobTitle);
        return new Given(
                row.getObject("task", UUID.class),
                row.getString("step"),
                answers(row.getString("answers")),
                author,
                row.getObject("completed_at", OffsetDateTime.class));
    }

    private Map<String, Object> answers(String stored) {
        return json.readValue(stored, ANSWERS);
    }
}
