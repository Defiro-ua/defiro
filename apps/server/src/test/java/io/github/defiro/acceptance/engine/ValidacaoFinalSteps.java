package io.github.defiro.acceptance.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.pt.Dado;
import io.cucumber.java.pt.E;
import io.cucumber.java.pt.Então;
import io.cucumber.java.pt.Quando;
import io.github.defiro.acceptance.AccessSteps;
import io.github.defiro.acceptance.Browser;
import io.github.defiro.engine.internal.ProcedureSeed;
import io.github.defiro.engine.internal.ProcedureSeed.Submitted;
import io.github.defiro.engine.internal.TestClosings;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * UC22, in Portuguese: validating and closing a procedure, through the Engine API as the web app
 * calls it. The Background goes through the same seed, Entra ID and browsers as the review stories
 * (UC17), in the steps of those stories (RequestSteps, ReviewSteps, and DocumentoSteps for the
 * Entra ID and the path), with two requests at once, which these steps follow by reference.
 *
 * <p>UC15's expenses and certificate are answers that hold the ids of their files, and the data of a
 * request never changes once submitted, so a request's answers are held until its approvals: then it
 * is submitted with them, and its files attached with those ids. Each scenario gets a new instance.
 */
public class ValidacaoFinalSteps {

    private static final String INBOX = "/api/engine/inbox";
    private static final String PROCEDURES = "/api/engine/procedures/";
    private static final String TASKS = "/api/engine/tasks/";
    private static final String FINAL_VALIDATION = "Validação final";
    private static final String CLOSING = "validou e fechou o procedimento";
    private static final String GENERATED = "Documento gerado: ";
    private static final ZoneId LISBON = ZoneId.of("Europe/Lisbon");
    private static final DateTimeFormatter SHOWN_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    // The time of day the closings «a 22/11/2026» are made at: the scenarios only give the day
    private static final LocalTime CLOSING_TIME = LocalTime.of(10, 0);
    // Returning needs a message unless there are notes (UC18); the scenario gives only the reason
    private static final String RETURN_MESSAGE = "Corrija o pedido, por favor.";

    private final Map<String, Pedido> pedidos = new LinkedHashMap<>();
    private String workflow;
    // The request the scenario is about, and the answers to its When
    private Pedido current;
    private Response response;
    private Response secondResponse;
    private Response received;
    private String closer;
    private byte[] documentAtClosing;
    private Instant actedFrom;
    private Instant actedTo;

    @Autowired
    org.springframework.jdbc.core.simple.JdbcClient jdbc;

    @Autowired
    io.github.defiro.acceptance.Organization organization;

    @Autowired
    RequestSteps requests;

    @Autowired
    ReviewSteps reviews;

    @Autowired
    AccessSteps access;

    @Autowired
    ProcedureSeed seed;

    @Autowired
    io.github.defiro.acceptance.SettableClock clock;

    @Autowired
    TestClosings.SwitchableRenderer renderer;

    /** A request of the scenario: what it is submitted with, and the task of each step it reached. */
    private static final class Pedido {
        final String reference;
        final String requester;
        final List<Map<String, String>> answers;
        final List<String> expenses = new ArrayList<>();
        // «Valor a reembolsar», as Finance answers it at «Verificação financeira»
        String toReimburse;
        final Map<UUID, String> files = new LinkedHashMap<>();
        final Map<String, UUID> tasks = new HashMap<>();
        UUID certificate;
        Submitted submitted;

        Pedido(String reference, String requester, List<Map<String, String>> answers) {
            this.reference = reference;
            this.requester = requester;
            this.answers = answers;
        }
    }

    // The Background

    @E("{person} submeteu o pedido {string} para {string} com")
    public void submeteuOPedido(String person, String reference, String workflow, DataTable answers) {
        this.workflow = workflow;
        List<Map<String, String>> rows = answers.asMaps().stream()
                .map(row -> Map.of("field", row.get("campo"), "answer", row.get("resposta")))
                .toList();
        current = new Pedido(reference, person, rows);
        pedidos.put(reference, current);
    }

    // «Despesas» is a files question (#94): it keeps the receipts' ids
    @E("com os comprovativos de despesas")
    public void comOsComprovativos(DataTable receipts) {
        for (String filename : receipts.asList()) {
            current.expenses.add(file(filename).toString());
        }
    }

    // A question of Finance's step (#93): the request's own copy of the workflow asks it
    @E("a Divisão Financeira indica {string} em «Valor a reembolsar»")
    public void indicaOValorAReembolsar(String value) {
        current.toReimburse = euros(value);
    }

    @E("com o certificado de presença {string}")
    public void comOCertificado(String filename) {
        current.certificate = file(filename);
    }

    // Each request is submitted now, with its expenses and certificate, and approved by whoever
    // handles each step before the last one: the requester's manager, then the given person.
    @E("os dois pedidos foram aprovados pela chefia de cada um e por {person}, e estão em «Validação final»")
    public void osDoisPedidosForamAprovados(String finance) {
        assertThat(pedidos).hasSize(2);
        List<String> path = requests.path(workflow);
        assertThat(path).as("the path").hasSize(4).endsWith(FINAL_VALIDATION);
        for (Pedido pedido : pedidos.values()) {
            submit(pedido);
            approve(managerOf(pedido.requester), pedido, path.get(1));
            Map<String, Object> answers = Map.of();
            if (pedido.toReimburse != null) {
                seed.ask(pedido.submitted, path.get(2), VALOR_ID, "Valor a reembolsar", "number");
                answers = Map.of(VALOR_ID, new java.math.BigDecimal(pedido.toReimburse));
            }
            approve(finance, pedido, path.get(2), answers);
            assertThat(pedido.tasks)
                    .as(pedido.reference + " reached " + FINAL_VALIDATION)
                    .containsKey(FINAL_VALIDATION);
        }
        current = null;
    }

    // «Rever» in the inbox
    @E("{person} aceitou os dois na sua caixa de tarefas")
    public void aceitouOsDois(String person) {
        for (Pedido pedido : pedidos.values()) {
            Response taken = browserOf(person).request().post(TASKS + finalTask(pedido) + "/take");
            assertThat(taken.statusCode())
                    .as(person + " takes " + pedido.reference)
                    .isEqualTo(200);
        }
    }

    /** For the screen steps, which act in a browser: the request the scenario is about. */
    void focusOn(String reference) {
        current = pedido(reference);
    }

    // What the request is like

    @Dado("que o pedido {string} não tem despesas")
    public void naoTemDespesas(String reference) {
        pedido(reference);
        seed.withoutExpenses(reference);
    }

    // A request of its own, with only the answer its path needs, waiting at its first review
    @Dado("que {person} submeteu o pedido {string}, que está em «Validação da chefia»")
    public void submeteuOPedidoQueEstaEm(String person, String reference) {
        Pedido pedido = new Pedido(reference, person, List.of(Map.of("field", "Motivo", "answer", "Formação")));
        pedidos.put(reference, pedido);
        submit(pedido);
        assertThat(requests.waitingAt()).isEqualTo("Validação da chefia");
        pedido.tasks.put(requests.waitingAt(), pedido.submitted.task());
    }

    @Dado("que a geração de documentos está a falhar")
    public void aGeracaoEstaAFalhar() {
        renderer.fail();
    }

    // Opening the request, and its checks

    /** Whether this scenario's requests of UC22 include it: HistoricoSteps opens the others. */
    boolean knows(String reference) {
        return pedidos.containsKey(reference);
    }

    // «{person} abre o pedido {string}», shared with UC25: HistoricoSteps hands it the requests it knows
    public void abreOPedido(String person, String reference) {
        current = pedido(reference);
        response = browserOf(person).request().get(PROCEDURES + reference);
        access.answered(response);
    }

    @Então("vê as verificações automáticas")
    public void veAsVerificacoes(DataTable checks) {
        List<Map<String, Object>> shown = checks().getList("checks");
        assertThat(shown)
                .extracting(check -> check.get("message"))
                .containsExactlyElementsOf(checks.asMaps().stream()
                        .map(row -> row.get("verificação"))
                        .toList());
        for (Map<String, String> row : checks.asMaps()) {
            assertThat(row.get("resultado")).as("a result the steps know").isIn("confirmado", "falha");
            assertThat(check(row.get("verificação")).get("passed"))
                    .as(row.get("verificação"))
                    .isEqualTo("confirmado".equals(row.get("resultado")));
        }
    }

    @Então("a verificação {string} falha")
    public void aVerificacaoFalha(String message) {
        checks();
        assertThat(check(message).get("passed")).as(message).isEqualTo(false);
    }

    // Why the check just named failed
    @E("diz {string}")
    public void diz(String detail) {
        List<Map<String, Object>> failed = checks().getList("checks.findAll { !it.passed }");
        assertThat(failed).extracting(check -> check.get("detail")).contains(detail);
    }

    @Então("não vê verificações automáticas")
    public void naoVeVerificacoes() {
        assertThat(checks().getList("checks")).isEmpty();
    }

    // «Validar e fechar», as the web app calls it

    @Quando("{person} valida e fecha o pedido {string}")
    public void validaEFecha(String person, String reference) {
        close(person, reference, false);
    }

    @Quando("{person} valida e fecha o pedido {string} sem confirmar as datas")
    public void validaEFechaSemConfirmar(String person, String reference) {
        close(person, reference, false);
    }

    @Quando("{person} valida e fecha o pedido {string}, confirmando as datas")
    public void validaEFechaConfirmando(String person, String reference) {
        close(person, reference, true);
    }

    // On that day, on the Engine's clock
    @Quando("{person} valida e fecha o pedido {string} a {}")
    public void validaEFechaA(String person, String reference, String day) {
        clock.setTo(LocalDate.parse(day, SHOWN_DATE)
                .atTime(CLOSING_TIME)
                .atZone(LISBON)
                .toInstant());
        close(person, reference, false);
    }

    // Twice, one right after the other, as a double click does
    @Quando("{person} valida e fecha o pedido {string} duas vezes seguidas")
    public void validaEFechaDuasVezes(String person, String reference) {
        close(person, reference, false);
        secondResponse = closing(person, pedido(reference), false);
    }

    // «(que ){person} validou e fechou o pedido {string}», shared with UC25: HistoricoSteps hands it these
    public void validouEFechou(String person, String reference) {
        close(person, reference, false);
        assertThat(response.statusCode()).as(person + " closes").isEqualTo(200);
        documentAtClosing = storedDocument(reference);
    }

    @Quando("ela tenta desfazer o fecho")
    public void tentaDesfazerOFecho() {
        assertThat(closer).as("who closed").isNotNull();
        response = browserOf(closer).request().post(TASKS + finalTask(current) + "/undo");
        access.answered(response);
    }

    // The approval at the step before the final validation
    @Quando("{person} desfaz a sua aprovação")
    public void desfazASuaAprovacao(String person) {
        response = browserOf(person).request().post(TASKS + financeTask(current) + "/undo");
        access.answered(response);
    }

    @Dado("que {person} desfez a sua aprovação do pedido {string}")
    public void desfezASuaAprovacao(String person, String reference) {
        current = pedido(reference);
        desfazASuaAprovacao(person);
        assertThat(response.statusCode()).as(person + " undoes").isEqualTo(200);
    }

    // Returning and rejecting at the final validation (UC18)

    @Quando("{person} devolve o pedido {string} por {string}")
    public void devolve(String person, String reference, String reason) {
        decide(person, reference, "return", reason, RETURN_MESSAGE);
    }

    @Quando("{person} rejeita o pedido {string} por {string}, com a mensagem {string}")
    public void rejeita(String person, String reference, String reason, String message) {
        decide(person, reference, "reject", reason, message);
    }

    @Então("o pedido volta para {person} para correção")
    public void voltaPara(String person) {
        assertThat(response.statusCode()).as("the request is returned").isEqualTo(200);
        assertThat(current.requester).isEqualTo(person);
        JsonPath request = requestAs(person, current);
        assertThat(request.getString("status")).isEqualTo("returned");
        assertThat(request.getBoolean("mine")).isTrue();
        // The path is a reviewer's to see (UC25)
        assertThat(stepOf(asAReviewer(current)))
                .isEqualTo(requests.path(workflow).getFirst());
    }

    @Então("o procedimento {string} termina como rejeitado")
    public void terminaComoRejeitado(String reference) {
        assertThat(response.statusCode()).as("the request is rejected").isEqualTo(200);
        assertThat(asTheRequester(pedido(reference)).getString("status")).isEqualTo("rejected");
    }

    // What the person is told, and what did not change

    @Então("é-lhe dito «{}»")
    public void eLheDito(String text) {
        assertThat(response.statusCode()).as("it is refused").isGreaterThanOrEqualTo(400);
        assertThat(response.jsonPath().getString("detail")).isEqualTo(text);
    }

    @Então("não lhe é permitido")
    public void naoLheEPermitido() {
        access.isNotAllowedTo();
    }

    @E("o pedido continua em «Validação final», com {person}, sem documento")
    public void continuaEmValidacaoFinalCom(String person) {
        continuaEm(FINAL_VALIDATION);
        // Still theirs, to try again
        assertThat(requestAs(person, current).getString("task"))
                .as("the task " + person + " has")
                .isEqualTo(finalTask(current).toString());
    }

    @E("o pedido continua em «Validação final», sem documento")
    public void continuaEmValidacaoFinal() {
        continuaEm(FINAL_VALIDATION);
    }

    @E("o pedido está em «Verificação financeira», sem documento")
    public void estaEmVerificacaoFinanceira() {
        continuaEm("Verificação financeira");
    }

    @E("não há documento de {string}")
    public void naoHaDocumentoDe(String reference) {
        assertThat(documentResponse(pedido(reference)).statusCode())
                .as("there is no document")
                .isEqualTo(404);
    }

    @E("o pedido {string} já não está na caixa de tarefas de {person} nem de {person}")
    public void jaNaoEstaNaCaixaDeTarefas(String reference, String person, String otherPerson) {
        assertThat(inboxOf(person)).doesNotContain(reference);
        assertThat(inboxOf(otherPerson)).doesNotContain(reference);
    }

    // A closed procedure, and its document

    @Então("o procedimento {string} está fechado")
    public void estaFechado(String reference) {
        closedWith(response, reference);
    }

    @Então("o procedimento {string} está fechado, com o documento {string}")
    public void estaFechadoComODocumento(String reference, String filename) {
        closedWith(response, reference);
        assertThat(response.jsonPath().getString("filename")).isEqualTo(filename);
        Response document = documentResponse(pedido(reference));
        assertThat(document.statusCode()).as("the document is there").isEqualTo(200);
        assertThat(document.contentType()).isEqualTo("application/pdf");
        assertThat(document.header("Content-Disposition")).contains(filename);
    }

    @Então("as duas vezes o procedimento {string} está fechado")
    public void asDuasVezesEstaFechado(String reference) {
        closedWith(response, reference);
        closedWith(secondResponse, reference);
        assertThat(secondResponse.jsonPath().getMap("$"))
                .as("the second answer is the first's")
                .isEqualTo(response.jsonPath().getMap("$"));
    }

    @E("há um só documento e um só registo do fecho no histórico")
    public void umSoDocumentoEUmSoRegisto() {
        assertThat(renderer.rendered()).as("orders generated").isEqualTo(1);
        assertThat(seed.document(current.reference)).as("the document").isPresent();
        List<String> history = asAReviewer(current).getList("history.text", String.class);
        assertThat(history.stream().filter(line -> line.contains(CLOSING))).hasSize(1);
        assertThat(history.stream().filter(line -> line.startsWith(GENERATED))).hasSize(1);
    }

    @E("o procedimento continua fechado, com o mesmo documento")
    public void continuaFechadoComOMesmoDocumento() {
        assertThat(asTheRequester(current).getString("status")).isEqualTo("closed");
        assertThat(storedDocument(current.reference)).isEqualTo(documentAtClosing);
        assertThat(documentResponse(current).asByteArray()).isEqualTo(documentAtClosing);
    }

    // Each row is the label of a line of the order and its value, read from the PDF's text
    @E("o documento mostra")
    public void oDocumentoMostra(DataTable lines) {
        String text = documentText(documentResponse(current));
        for (Map<String, String> row : lines.asMaps()) {
            assertThat(text).contains(row.get("linha") + " " + row.get("valor"));
        }
    }

    @Então("o documento de {string} mostra {string} como {string}")
    public void oDocumentoDeMostra(String reference, String line, String value) {
        current = pedido(reference);
        mostra(line, value);
    }

    // UC23: the document as the person receives it, whoever asks for it
    @Quando("{person} recebe o documento de {string}")
    public void recebeODocumento(String person, String reference) {
        received = browserOf(person).request().get(PROCEDURES + reference + "/document");
        current = null;
    }

    @E("mostra {string} como {string}")
    public void mostra(String line, String value) {
        assertThat(documentText(received != null && current == null ? received : documentResponse(current)))
                .contains(line + " " + value);
    }

    // The history (UC25)

    @Então("as entradas mais recentes do histórico, com a data e a hora do fecho, são")
    public void asEntradasMaisRecentes(DataTable entries) {
        JsonPath request = asAReviewer(current);
        List<String> texts = request.getList("history.text", String.class);
        List<String> times = request.getList("history.at", String.class);
        List<String> expected =
                entries.asMaps().stream().map(row -> row.get("entrada")).toList();
        int newest = texts.size() - 1;
        for (int k = 0; k < expected.size(); k++) {
            assertThat(texts.get(newest - k)).isEqualTo(expected.get(k));
            assertThat(OffsetDateTime.parse(times.get(newest - k)).toInstant())
                    .as("the date and time of " + expected.get(k))
                    .isBetween(actedFrom.minusSeconds(1), actedTo.plusSeconds(1));
        }
    }

    /** Whether this is one of UC22's scenarios, which seed their own requests. */
    boolean inScenario() {
        return !pedidos.isEmpty();
    }

    // «o histórico mostra {string}», shared with UC25: HistoricoSteps hands it UC22's scenarios
    public void oHistoricoMostra(String entry) {
        assertThat(asAReviewer(current).getList("history.text", String.class)).contains(entry);
    }

    @E("o histórico não regista o fecho")
    public void oHistoricoNaoRegistaOFecho() {
        assertThat(asAReviewer(current).getList("history.text", String.class))
                .noneMatch(line -> line.contains(CLOSING) || line.startsWith(GENERATED));
    }

    // The requests

    private Pedido pedido(String reference) {
        Pedido pedido = pedidos.get(reference);
        assertThat(pedido).as("the request " + reference).isNotNull();
        return pedido;
    }

    private void submit(Pedido pedido) {
        Map<String, Object> more = new LinkedHashMap<>();
        if (!pedido.expenses.isEmpty()) {
            more.put("despesas", pedido.expenses);
        }
        if (pedido.certificate != null) {
            more.put("certificado", pedido.certificate.toString());
        }
        pedido.submitted = requests.submitted(pedido.requester, pedido.reference, workflow, pedido.answers, more);
        pedido.files.forEach((id, filename) -> seed.attach(pedido.submitted, id, filename, contentOf(filename)));
    }

    // A file of the request being written, with the id its answers will name
    private UUID file(String filename) {
        assertThat(current).as("a request being submitted").isNotNull();
        UUID id = UUID.randomUUID();
        current.files.put(id, filename);
        return id;
    }

    // As the inbox does: «Rever», then «Aprovar»
    private void approve(String person, Pedido pedido, String step) {
        approve(person, pedido, step, Map.of());
    }

    private void approve(String person, Pedido pedido, String step, Map<String, Object> answers) {
        UUID task = step.equals(requests.path(workflow).get(1)) ? pedido.submitted.task() : pedido.tasks.get(step);
        assertThat(task).as("the task of " + step).isNotNull();
        pedido.tasks.put(step, task);
        Browser browser = browserOf(person);
        assertThat(browser.request().post(TASKS + task + "/take").statusCode())
                .as(person + " takes " + pedido.reference)
                .isEqualTo(200);
        var request = browser.request();
        if (!answers.isEmpty()) {
            request = request.contentType(io.restassured.http.ContentType.JSON).body(Map.of("answers", answers));
        }
        Response approved = request.post(TASKS + task + "/approve");
        assertThat(approved.statusCode())
                .as(person + " approves " + pedido.reference)
                .isEqualTo(200);
        pedido.tasks.put(
                approved.jsonPath().getString("nextStep"),
                UUID.fromString(approved.jsonPath().getString("nextTask")));
    }

    private void close(String person, String reference, boolean datesAccepted) {
        current = pedido(reference);
        closer = person;
        actedFrom = Instant.now();
        response = closing(person, current, datesAccepted);
        actedTo = Instant.now();
        access.answered(response);
    }

    private Response closing(String person, Pedido pedido, boolean datesAccepted) {
        return browserOf(person)
                .request()
                .contentType(ContentType.JSON)
                .body(Map.of("datesAccepted", datesAccepted))
                .post(TASKS + finalTask(pedido) + "/close");
    }

    private void decide(String person, String reference, String decision, String reason, String message) {
        current = pedido(reference);
        response = browserOf(person)
                .request()
                .contentType(ContentType.JSON)
                .body(Map.of("reasons", List.of(reason), "message", message))
                .post(TASKS + finalTask(current) + "/" + decision);
        access.answered(response);
    }

    private UUID finalTask(Pedido pedido) {
        UUID task = pedido.tasks.get(FINAL_VALIDATION);
        assertThat(task).as("the final validation of " + pedido.reference).isNotNull();
        return task;
    }

    private UUID financeTask(Pedido pedido) {
        UUID task = pedido.tasks.get(requests.path(workflow).get(2));
        assertThat(task).as("the step before the final validation").isNotNull();
        return task;
    }

    private void closedWith(Response answer, String reference) {
        assertThat(answer.statusCode()).as("it closes").isEqualTo(200);
        assertThat(answer.jsonPath().getString("reference")).isEqualTo(reference);
        assertThat(asTheRequester(pedido(reference)).getString("status")).isEqualTo("closed");
    }

    private void continuaEm(String step) {
        JsonPath request = asAReviewer(current);
        assertThat(request.getString("status")).isEqualTo("in-progress");
        assertThat(stepOf(request)).isEqualTo(step);
        assertThat(documentResponse(current).statusCode())
                .as("there is no document")
                .isEqualTo(404);
        assertThat(seed.document(current.reference)).as("no document is stored").isEmpty();
    }

    // What the API answers

    private Browser browserOf(String person) {
        return reviews.browserOf(person);
    }

    private JsonPath checks() {
        assertThat(response.statusCode()).as("the request opens").isEqualTo(200);
        return response.jsonPath();
    }

    private Map<String, Object> check(String message) {
        Map<String, Object> check = response.jsonPath().getMap("checks.find { it.message == '%s' }".formatted(message));
        assertThat(check).as("the check «" + message + "»").isNotNull();
        return check;
    }

    // Only reviewers see the history and the path (UC25): the requester sees «Estado do pedido»
    private JsonPath asAReviewer(Pedido pedido) {
        return requestAs(closer != null ? closer : FINAL_REVIEWER, pedido);
    }

    private JsonPath asTheRequester(Pedido pedido) {
        return requestAs(pedido.requester, pedido);
    }

    private static final String FINAL_REVIEWER = "Joana Pires";

    private JsonPath requestAs(String person, Pedido pedido) {
        Response request = browserOf(person).request().get(PROCEDURES + pedido.reference);
        assertThat(request.statusCode()).isEqualTo(200);
        return request.jsonPath();
    }

    private static String stepOf(JsonPath request) {
        return request.getString("path.find { it.id == '%s' }.name".formatted(request.getString("currentStep")));
    }

    private List<String> inboxOf(String person) {
        Response inbox = browserOf(person).request().get(INBOX);
        assertThat(inbox.statusCode()).isEqualTo(200);
        return inbox.jsonPath().getList("reference", String.class);
    }

    // As the requester downloads it (UC23)
    private Response documentResponse(Pedido pedido) {
        return browserOf(pedido.requester).request().get(PROCEDURES + pedido.reference + "/document");
    }

    private byte[] storedDocument(String reference) {
        return seed.document(reference)
                .orElseThrow(() -> new AssertionError("no document of " + reference))
                .content();
    }

    // The order's text, its lines in the order they are laid out, spaces made single
    private String documentText(Response document) {
        assertThat(document.statusCode()).as("the document is there").isEqualTo(200);
        try (PDDocument pdf = Loader.loadPDF(document.asByteArray())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(pdf).replaceAll("\\s+", " ");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // «43,20 €» as UC15 keeps it, «43.20»
    private static final String VALOR_ID = "valor_reembolsar";

    private static String euros(String shown) {
        return shown.replace("€", "").replace(" ", "").replace(",", ".").strip();
    }

    // Stands for the file's bytes, as RequestSteps does
    private static byte[] contentOf(String filename) {
        return ("Conteúdo de " + filename).getBytes(StandardCharsets.UTF_8);
    }

    // The requester's «Chefia direta», as the organization has them
    private String managerOf(String person) {
        return jdbc.sql("""
                        select m.name from identity.app_user p join identity.app_user m on m.id = p.manager_id
                        where p.id = :id""")
                .param("id", organization.id(person))
                .query(String.class)
                .single();
    }
}
