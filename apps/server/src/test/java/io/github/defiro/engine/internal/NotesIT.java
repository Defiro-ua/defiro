package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.engine.internal.Notes.Note;
import io.github.defiro.engine.internal.Notes.NoteFrom;
import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

// The mockup's request and Rui's note on it; the steps are handled by units, so the test needs no
// group ids.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class NotesIT {

    static final String NOTE = "Indicou 10/11/2026; o certificado de presença diz 09/11/2026.";
    static final String INCORRECT = "Preenchido incorretamente";
    static final String LATE = "Fora do prazo legal";
    static final FieldSpecification REGRESSO =
            new FieldSpecification("regresso", "Regresso", "date-time", true, List.of());

    // They join before the request is submitted, so they are the candidates of its tasks
    Person ana;
    Person rui;
    Person segunda;
    Person carla;
    Person publisher;

    @Autowired
    Staff staff;

    @Autowired
    NoteEditor editor;

    @Autowired
    Decisions decisions;

    @Autowired
    Requests requests;

    @Autowired
    ProcedureSeed seed;

    @Autowired
    Corrections corrections;

    @Autowired
    Deployment deployment;

    final String reference = "IT-" + UUID.randomUUID().toString().substring(0, 8);
    ProcedureSeed.Submitted submitted;
    StepSpecification review;
    UUID task;

    @BeforeEach
    void ruiTookTheRequestAnaSubmitted() {
        staff.startWithNobody();
        ana = staff.join("Ana Ferreira", "Divisão de Obras Municipais", "Técnica Superior");
        rui = staff.join("Rui Matos", "Divisão de Obras Municipais", "Chefe de Divisão");
        segunda = staff.join("Segunda Chefia", "Divisão de Obras Municipais", "Chefe de Divisão");
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        publisher = staff.join("Sofia Almeida", null, null);
        StepSpecification request = step("Pedido", "submission", "Todos os trabalhadores");
        review = step("Validação da chefia", "review", "Divisão de Obras Municipais");
        StepSpecification finance = step("Verificação financeira", "final-validation", "Divisão Financeira");
        List<StepSpecification> steps = List.of(request, review, finance);
        UUID draft = UUID.randomUUID();
        int version = deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", steps, Flows.asTheDesigner(steps)),
                new Publication(publisher.id(), draft, 1));
        submitted = seed.submit(
                reference,
                draft,
                version,
                review,
                ana.id(),
                new RequestData.Requester(
                        "Ana Ferreira", "Técnica Superior", "Divisão de Obras Municipais", "Rui Matos"),
                Map.of("regresso", "2026-11-10T19:40"));
        task = submitted.task();
        decisions.take(task, rui);
    }

    @Test
    void aNoteOnAnAnswerKeepsItsLabel() {
        assertThat(editor.put(task, "regresso", NOTE, rui)).contains(new Note("regresso", "Regresso", NOTE));
        assertThat(mine()).containsExactly(new Note("regresso", "Regresso", NOTE));
    }

    @Test
    void aNoteOnAFileIsLabelledWithItsName() {
        UUID file = seed.attach(submitted, "fatura_hotel.pdf", new byte[] {1});

        editor.put(task, Notes.fileField(file), NOTE, rui);

        assertThat(mine()).containsExactly(new Note(Notes.fileField(file), "fatura_hotel.pdf", NOTE));
    }

    @Test
    void changingANoteReplacesIt() {
        editor.put(task, "regresso", NOTE, rui);

        editor.put(task, "regresso", "Falta o certificado de presença com o carimbo da entidade formadora.", rui);

        assertThat(mine())
                .extracting(Note::text)
                .containsExactly("Falta o certificado de presença com o carimbo da entidade formadora.");
    }

    @Test
    void deletingANoteRemovesIt() {
        editor.put(task, "regresso", NOTE, rui);

        assertThat(editor.delete(task, "regresso", rui)).isTrue();
        assertThat(mine()).isEmpty();
        assertThat(editor.delete(task, "regresso", rui))
                .as("a note no longer there")
                .isFalse();
    }

    @Test
    void anEmptyOrTooLongNoteOrOneOnNoFieldIsRefused() {
        assertThatThrownBy(() -> editor.put(task, "regresso", "   ", rui)).isInstanceOf(InvalidNoteException.class);
        assertThatThrownBy(() -> editor.put(task, "regresso", "x".repeat(1001), rui))
                .isInstanceOf(InvalidNoteException.class);
        assertThatThrownBy(() -> editor.put(task, "unit", NOTE, rui)).isInstanceOf(InvalidNoteException.class);
        assertThatThrownBy(() -> editor.put(task, Notes.fileField(UUID.randomUUID()), NOTE, rui))
                .isInstanceOf(InvalidNoteException.class);
        assertThat(editor.put(task, "regresso", "x".repeat(1000), rui))
                .as("1000 characters")
                .isPresent();
    }

    @Test
    void onlyWhoTookTheTaskWritesNotes() {
        assertThatThrownBy(() -> editor.put(task, "regresso", NOTE, segunda)).isInstanceOf(NotAllowedException.class);
    }

    @Test
    void notesNoLongerChangeOnceTheReviewerDecided() {
        editor.put(task, "regresso", NOTE, rui);
        decisions.approve(task, Map.of(), rui);

        assertThatThrownBy(() -> editor.put(task, "regresso", "Outra", rui)).isInstanceOf(NotAllowedException.class);
        assertThatThrownBy(() -> editor.delete(task, "regresso", rui)).isInstanceOf(NotAllowedException.class);
    }

    @Test
    void untilTheDecisionNobodyElseSeesThem() {
        editor.put(task, "regresso", NOTE, rui);

        Requests.Request seen = requests.open(reference, segunda).orElseThrow();
        assertThat(seen.notes()).isEmpty();
        assertThat(seen.notesFrom()).isEmpty();
    }

    @Test
    void approvingSendsThemToTheNextStepAndTheHistoryCountsThem() {
        editor.put(task, "regresso", NOTE, rui);

        decisions.approve(task, Map.of(), rui);

        assertThat(requests.open(reference, carla).orElseThrow().notesFrom())
                .containsExactly(new NoteFrom("regresso", "Regresso", NOTE, "Rui Matos, Chefe de Divisão"));
        Requests.Request asAna = requests.open(reference, ana).orElseThrow();
        assertThat(asAna.notesFrom())
                .as("the requester, while the request goes on")
                .isEmpty();
        // The history is the reviewers': Ana gets the request's state instead (UC25)
        assertThat(requests.open(reference, rui).orElseThrow().history())
                .extracting(History.Line::text)
                .contains("Rui Matos, Chefe de Divisão, aprovou o passo «Validação da chefia» com 1 nota");
    }

    @Test
    void undoingGivesThemBackToTheReviewer() {
        editor.put(task, "regresso", NOTE, rui);
        decisions.approve(task, Map.of(), rui);

        decisions.undo(task, rui);

        assertThat(mine()).containsExactly(new Note("regresso", "Regresso", NOTE));
        assertThat(editor.put(task, "regresso", "Outra", rui)).isPresent();
    }

    @Test
    void releasingTheTaskDiscardsThem() {
        editor.put(task, "regresso", NOTE, rui);

        decisions.release(task, rui);
        decisions.take(task, rui);

        assertThat(mine()).isEmpty();
    }

    @Test
    void aReturnGivesTheRequesterTheNotesOfWhoReturnedItOnly() {
        editor.put(task, "regresso", NOTE, rui);
        UUID next = decisions.approve(task, Map.of(), rui).orElseThrow().nextTask();
        decisions.take(next, carla);
        editor.put(next, "regresso", "Outra", carla);

        decisions.sendBack(next, List.of(INCORRECT), "", carla);

        assertThat(asTheRequester().notesFrom())
                .containsExactly(
                        new NoteFrom("regresso", "Regresso", "Outra", "Carla Dias, Técnica da Divisão Financeira"));
    }

    @Test
    void aRejectionGivesTheRequesterNoNotes() {
        editor.put(task, "regresso", NOTE, rui);

        decisions.reject(task, List.of(LATE), "Mensagem de rejeição", rui);

        assertThat(asTheRequester().notesFrom()).isEmpty();
    }

    @Test
    void theRequesterNoLongerHasThemOnceTheRequestIsResubmitted() {
        editor.put(task, "regresso", NOTE, rui);
        decisions.sendBack(task, List.of(INCORRECT), "", rui);
        corrections.resubmit(reference, 1, Map.of("regresso", "2026-11-10T19:40"), ana);

        assertThat(asTheRequester().notesFrom()).isEmpty();
    }

    private Requests.Request asTheRequester() {
        return requests.open(reference, ana).orElseThrow();
    }

    private List<Note> mine() {
        return requests.open(reference, rui).orElseThrow().notes();
    }

    private static StepSpecification step(String name, String plugin, String handledBy) {
        return new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef(plugin, "0.1.0"),
                name,
                handledBy,
                null,
                List.of(INCORRECT),
                List.of(LATE),
                "submission".equals(plugin) ? List.of(REGRESSO) : List.of());
    }
}
