package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.entry;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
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

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class CorrectionsIT {

    static final String INCORRECT = "Preenchido incorretamente";
    static final String MESSAGE = "Corrija o destino, por favor.";
    static final String NOTE = "O destino é a cidade da formação.";
    static final String CARLA_IS_CHANGING_IT =
            "Aguarde um momento, Carla Dias, Técnica da Divisão Financeira, está a alterar o passo anterior.";

    @Autowired
    Corrections corrections;

    @Autowired
    NewRequests newRequests;

    @Autowired
    Attachments attachments;

    @Autowired
    Decisions decisions;

    @Autowired
    NoteEditor notes;

    @Autowired
    Procedures procedures;

    @Autowired
    Tasks tasks;

    @Autowired
    AuditLog auditLog;

    @Autowired
    Deployment deployment;

    @Autowired
    Staff staff;

    Person ana;
    Person carla;
    Person sofia;

    String reference;
    UUID procedure;
    String certificate;
    UUID returnedTask;

    @BeforeEach
    void carlaReturnedTheRequestAnaSubmitted() {
        staff.startWithNobody();
        // Ana makes the request; Carla reviews it, in the unit of the first review step
        ana = staff.join("Ana Ferreira", "Divisão de Obras Municipais", "Técnica Superior");
        staff.reportsTo(ana, staff.join("Rui Matos", "Divisão de Obras Municipais", "Chefe de Divisão"));
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira");
        sofia = staff.join("Sofia Almeida", "Modernização Administrativa", "Gestora de workflows");
        UUID draft = UUID.randomUUID();
        deploy(draft);
        reference = newRequests.start(draft, ana).orElseThrow().reference();
        procedure = procedures.find(reference).orElseThrow().id();
        certificate = attachments
                .attach(reference, "certificado", "certificado.pdf", AttachmentsTest.PDF, ana)
                .orElseThrow()
                .id()
                .toString();
        newRequests.submit(reference, Map.of("destino", "Lisbo"), ana);
        UUID task = tasks.openOf(procedure).getFirst().id();
        decisions.take(task, carla);
        notes.put(task, "destino", NOTE, carla);
        decisions.sendBack(task, List.of(INCORRECT), MESSAGE, carla);
        returnedTask = task;
    }

    @Test
    void aReturnedRequestIsListedForItsRequesterWithWhoReturnedItAndWhy() {
        assertThat(corrections.returnedTo(ana)).singleElement().satisfies(returned -> {
            assertThat(returned.reference()).isEqualTo(reference);
            assertThat(returned.workflow()).isEqualTo("Ajudas de custo");
            assertThat(returned.by()).isEqualTo("Carla Dias, Técnica da Divisão Financeira");
            assertThat(returned.reasons()).containsExactly(INCORRECT);
            assertThat(returned.at()).isNotNull();
        });
        assertThat(corrections.returnedTo(carla)).isEmpty();
    }

    @Test
    void theCorrectionStartsFromTheLastVersionWithTheNotesOfTheReturn() {
        Corrections.Correction correction =
                corrections.correction(reference, ana).orElseThrow();

        assertThat(correction.version()).isEqualTo(1);
        assertThat(correction.answers()).containsEntry("destino", "Lisbo");
        assertThat(correction.files())
                .containsExactly(
                        new Corrections.KeptFile(UUID.fromString(certificate), "certificado", "certificado.pdf"));
        assertThat(correction.returned().reasons()).containsExactly(INCORRECT);
        assertThat(correction.returned().message()).isEqualTo(MESSAGE);
        assertThat(correction.notes()).singleElement().satisfies(note -> {
            assertThat(note.field()).isEqualTo("destino");
            assertThat(note.text()).isEqualTo(NOTE);
        });
    }

    @Test
    void resubmittingAddsTheNextVersionAndStartsAgainFromTheFirstReview() {
        Corrections.Resubmitted resubmitted = corrections
                .resubmit(reference, 1, Map.of("destino", "Lisboa"), ana)
                .orElseThrow();

        assertThat(resubmitted)
                .isEqualTo(new Corrections.Resubmitted(reference, 2, "Verificação financeira", "Divisão Financeira"));
        RequestData now = procedures.request(procedure);
        assertThat(now.version()).isEqualTo(2);
        assertThat(now.answers()).containsEntry("destino", "Lisboa").containsEntry("certificado", List.of(certificate));
        assertThat(procedures.find(reference).orElseThrow().state()).isEqualTo(Procedures.IN_PROGRESS);
        assertThat(tasks.openOf(procedure))
                .singleElement()
                .satisfies(task -> assertThat(task.id()).isNotNull());
        assertThat(auditLog.of(procedure).getLast().action()).isEqualTo(History.RESUBMITTED);
        assertThat(auditLog.of(procedure).getLast().details()).containsEntry("version", 2);
        assertThat(corrections.returnedTo(ana)).isEmpty();
    }

    @Test
    void aCorrectionIsCheckedAsTheRequestWas() {
        Map<String, String> problems = catchThrowableOfType(
                        InvalidAnswersException.class,
                        () -> corrections.resubmit(reference, 1, Map.of("destino", " "), ana))
                .fields();

        assertThat(problems).containsExactly(entry("destino", "Preencha «Destino»."));
        assertThat(procedures.request(procedure).version()).isEqualTo(1);
        assertThat(procedures.find(reference).orElseThrow().state()).isEqualTo(Procedures.RETURNED);
    }

    @Test
    void aFileAttachedWhileCorrectingGoesWithTheNewVersion() {
        UUID ticket = attachments
                .attach(reference, "outros", "bilhete.pdf", AttachmentsTest.PDF, ana)
                .orElseThrow()
                .id();

        corrections.resubmit(reference, 1, Map.of("destino", "Lisboa"), ana);

        assertThat(procedures.request(procedure).answers()).containsEntry("outros", List.of(ticket.toString()));
    }

    @Test
    void onlyItsRequesterCorrectsARequest() {
        assertThat(corrections.correction(reference, carla)).isEmpty();
        assertThat(corrections.resubmit(reference, 1, Map.of("destino", "Lisboa"), carla))
                .isEmpty();
        assertThat(procedures.find(reference).orElseThrow().state()).isEqualTo(Procedures.RETURNED);
    }

    @Test
    void aRequestIsResubmittedOnlyOnce() {
        corrections.resubmit(reference, 1, Map.of("destino", "Lisboa"), ana);

        assertThatThrownBy(() -> corrections.resubmit(reference, 1, Map.of("destino", "Porto"), ana))
                .isInstanceOf(NotReturnedException.class)
                .hasMessage("O pedido " + reference + " não está à espera de correção.");
        assertThat(corrections.correction(reference, ana)).isEmpty();
    }

    @Test
    void theRequesterWaitsWhileTheReviewerUndoesTheReturn() {
        decisions.undo(returnedTask, carla);

        assertThatThrownBy(() -> corrections.resubmit(reference, 1, Map.of("destino", "Lisboa"), ana))
                .isInstanceOf(WaitException.class)
                .hasMessage(
                        "Aguarde um momento, Carla Dias, Técnica da Divisão Financeira, está a alterar o passo anterior.");
        assertThat(procedures.request(procedure).version()).isEqualTo(1);
    }

    @Test
    void theCorrectionWaitsWhileTheReviewerUndoesTheReturn() {
        decisions.undo(returnedTask, carla);

        assertThatThrownBy(() -> corrections.correction(reference, ana))
                .isInstanceOf(WaitException.class)
                .hasMessage(CARLA_IS_CHANGING_IT);
    }

    @Test
    void attachingAndRemovingWaitWhileTheReviewerUndoesTheReturn() {
        decisions.undo(returnedTask, carla);

        assertThatThrownBy(() -> attachments.attach(reference, "outros", "bilhete.pdf", AttachmentsTest.PDF, ana))
                .isInstanceOf(WaitException.class)
                .hasMessage(CARLA_IS_CHANGING_IT);
        assertThatThrownBy(() -> attachments.remove(reference, UUID.fromString(certificate), ana))
                .isInstanceOf(WaitException.class)
                .hasMessage(CARLA_IS_CHANGING_IT);
    }

    @Test
    void nothingIsSentAgainWhenNobodyCanHandleTheFirstReviewAndTheHistoryKeepsTheAttempt() {
        // Carla was the only one in the unit of the first review step
        staff.deactivate(carla);

        assertThatThrownBy(() -> corrections.resubmit(reference, 1, Map.of("destino", "Lisboa"), ana))
                .isInstanceOf(NobodyToHandleException.class);

        assertThat(procedures.request(procedure).version()).isEqualTo(1);
        assertThat(procedures.find(reference).orElseThrow().state()).isEqualTo(Procedures.RETURNED);
        assertThat(auditLog.of(procedure).getLast()).satisfies(entry -> {
            assertThat(entry.action()).isEqualTo("failed");
            assertThat(entry.actor()).isEqualTo(ana.id());
            assertThat(entry.details()).containsEntry("nextStep", "Verificação financeira");
        });
    }

    // A request with a destination and a certificate, then a review that may send it back
    private void deploy(UUID draft) {
        StepSpecification request = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("submission", "0.1.0"),
                "Pedido",
                "Todos os trabalhadores",
                null,
                List.of(),
                List.of(),
                List.of(
                        NewRequestsIT.DESTINO,
                        new FieldSpecification("certificado", "Certificado de presença", "files", true, List.of()),
                        new FieldSpecification("outros", "Outros documentos", "files", false, List.of())));
        StepSpecification review = new StepSpecification(
                UUID.randomUUID().toString(),
                new PluginRef("review", "0.1.0"),
                "Verificação financeira",
                "Divisão Financeira",
                5,
                List.of(INCORRECT),
                List.of(),
                List.of());
        List<StepSpecification> steps = List.of(request, review);
        deployment.deploy(
                new WorkflowSpecification(
                        WorkflowSpecification.SCHEMA_VERSION, "Ajudas de custo", steps, Flows.asTheDesigner(steps)),
                new Publication(sofia.id(), draft, 1));
    }
}
