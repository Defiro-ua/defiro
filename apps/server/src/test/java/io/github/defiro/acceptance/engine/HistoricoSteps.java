package io.github.defiro.acceptance.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.datatable.DataTable;
import io.cucumber.java.pt.Dado;
import io.cucumber.java.pt.Então;
import io.cucumber.java.pt.Quando;
import io.github.defiro.acceptance.Organization;
import io.github.defiro.acceptance.identity.IdentitySteps;
import io.restassured.path.json.JsonPath;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * UC25 in Portuguese, as the feature reads: the Background and the reading of a request's history.
 * Each step delegates to the English step classes, which hold the real work; only the table headers
 * are translated.
 */
public class HistoricoSteps {

    private static final Map<String, String> HEADERS = Map.of(
            "nome", "name",
            "unidade", "unit",
            "cargo", "job title",
            "chefia", "manager",
            "grupos", "groups",
            "passo", "step",
            "tratado por", "handled by",
            "motivos de devolução", "reasons to return",
            "motivos de rejeição", "reasons to reject",
            "campo", "field");

    @Autowired
    IdentitySteps identity;

    @Autowired
    RequestSteps requests;

    @Autowired
    ValidacaoFinalSteps finalValidation;

    @Autowired
    ReviewSteps review;

    @Autowired
    RejectSteps rejections;

    @Autowired
    Organization organization;

    // No screen shows the views yet: the steps read them in the audit log
    @Autowired
    JdbcClient jdbc;

    private static final String FINANCIAL_STEP = "Verificação financeira";
    private static final String FINAL_STEP = "Validação final";
    // A reason of «Validação da chefia» for each, as the Background has them, and the outline's message
    private static final String RETURNED_FOR = "Preenchido incorretamente";
    private static final String REJECTED_FOR = "Fora do prazo legal";
    private static final String MESSAGE = "Corrija o pedido, por favor.";
    private static final String VIEWED = "viewed";
    private static final String VIEWED_FILE = "viewed-file";

    // The request as the last «abre o pedido» got it
    private JsonPath opened;
    // The time of the closing: the stand-in's, as the database stamps it
    private Instant closedFrom;
    private Instant closedTo;
    // The database's clock before the first of two openings, and between the two
    private Instant firstFrom;
    private Instant secondFrom;

    @Dado("que estas pessoas trabalham na organização")
    public void estasPessoasTrabalhamNaOrganizacao(DataTable people) {
        identity.thesePeopleWorkInTheOrganization(english(people));
    }

    @Dado("{person} submeteu o pedido {string} de {string} com")
    public void submeteuOPedido(String person, String reference, String workflow, DataTable answers) {
        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of("field", "answer"));
        answers.asLists().stream().skip(1).forEach(rows::add);
        requests.submittedTheRequest(person, reference, workflow, DataTable.create(rows, answers.getTableConverter()));
    }

    @Dado("com os ficheiros {string} e {string}")
    public void comOsFicheiros(String file, String otherFile) {
        requests.withTheFiles(file, otherFile);
    }

    @Dado("(que ){person} aprovou o pedido {string}")
    public void aprovouOPedido(String person, String reference) {
        review.approvedTheRequest(person, reference);
    }

    @Dado("(que ){person} o aprovou no passo {string}")
    public void oAprovouNoPasso(String person, String step) {
        review.approvedItAt(person, step);
    }

    @Dado("(que ){person} devolveu o pedido {string} por {string}, com a mensagem {string}")
    public void devolveuOPedido(String person, String reference, String reasons, String message) {
        // As the web app does: «Rever» takes the task, then the reviewer decides
        review.takesTheRequest(person, reference);
        rejections.returnedTheRequest(person, reference, reasons, message);
    }

    @Dado("(que ){person} corrigiu {string} para {string}, reenviando o pedido como versão {int}")
    public void corrigiuEReenviou(String person, String field, String answer, int version) {
        resubmit(person, Map.of(field, answer), List.of(), version);
    }

    @Dado("(que ){person} juntou {string}, reenviando o pedido como versão {int}")
    public void juntouEReenviou(String person, String file, int version) {
        resubmit(person, Map.of(), List.of(file), version);
    }

    @Dado("(que ){person} corrigiu {string} para {string} e juntou {string}, reenviando o pedido como versão {int}")
    public void corrigiuJuntouEReenviou(String person, String field, String answer, String file, int version) {
        resubmit(person, Map.of(field, answer), List.of(file), version);
    }

    // Stands in for UC22 (Bernardo): as the web app does, «Rever» takes the task before the reviewer acts
    @Dado("(que ){person} validou e fechou o pedido {string}")
    public void validouEFechouOPedido(String person, String reference) {
        if (finalValidation.knows(reference)) {
            finalValidation.validouEFechou(person, reference);
            return;
        }
        review.takesItAt(person, FINAL_STEP);
        closedFrom = Instant.now();
        requests.closed(person, reference);
        closedTo = Instant.now();
    }

    @Quando("{person} abre o pedido {string}")
    public void abreOPedido(String person, String reference) {
        // The same words in UC22, for the requests it seeded itself
        if (finalValidation.knows(reference)) {
            finalValidation.abreOPedido(person, reference);
            return;
        }
        review.opensTheRequest(person, reference);
        assertThat(review.lastResponse().statusCode())
                .as(person + " opens " + reference)
                .isEqualTo(200);
        opened = review.lastResponse().jsonPath();
    }

    @Quando("{person} abre o pedido {string} duas vezes")
    public void abreOPedidoDuasVezes(String person, String reference) {
        firstFrom = databaseNow();
        abreOPedido(person, reference);
        secondFrom = databaseNow();
        abreOPedido(person, reference);
    }

    @Quando("{person} abre o ficheiro {string} do pedido {string} duas vezes")
    public void abreOFicheiroDuasVezes(String person, String filename, String reference) {
        firstFrom = databaseNow();
        abreOFicheiro(person, filename, reference);
        secondFrom = databaseNow();
        abreOFicheiro(person, filename, reference);
    }

    // The clock that stamps the audit log, so a time is compared with no difference between clocks
    private Instant databaseNow() {
        return jdbc.sql("select clock_timestamp()")
                .query(OffsetDateTime.class)
                .single()
                .toInstant();
    }

    @Quando("{person} abre o pedido {string} e o ficheiro {string}")
    public void abreOPedidoEOFicheiro(String person, String reference, String filename) {
        abreOPedido(person, reference);
        abreOFicheiro(person, filename, reference);
    }

    @Dado("(que ){person} abriu o pedido {string}")
    public void abriuOPedido(String person, String reference) {
        abreOPedido(person, reference);
    }

    @Dado("(que ){person} abriu o pedido {string} e o ficheiro {string}")
    public void abriuOPedidoEOFicheiro(String person, String reference, String filename) {
        abreOPedidoEOFicheiro(person, reference, filename);
    }

    @Então(
            "o registo de auditoria guarda uma consulta de {person} à versão {int} do pedido {string}, com a data e a hora da primeira")
    public void guardaUmaConsultaDaVersao(String person, int version, String reference) {
        List<View> views = views(person, VIEWED).stream()
                .filter(view -> view.reference().equals(reference)
                        && String.valueOf(version).equals(view.of()))
                .toList();
        assertThat(views).as(person + "'s views of version " + version).hasSize(1);
        assertTheFirst(views.getFirst(), person);
    }

    @Então(
            "o registo de auditoria guarda uma consulta de {person} ao ficheiro {string}, com a data e a hora da primeira")
    public void guardaUmaConsultaDoFicheiro(String person, String filename) {
        String file = requests.fileId(filename).toString();
        List<View> views = views(person, VIEWED_FILE).stream()
                .filter(view -> file.equals(view.of()))
                .toList();
        assertThat(views).as(person + "'s views of " + filename).hasSize(1);
        assertThat(views.getFirst().filename()).isEqualTo(filename);
        assertTheFirst(views.getFirst(), person);
    }

    @Então("o registo de auditoria guarda as consultas de {person} às versões {int} e {int} do pedido {string}")
    public void guardaAsConsultasDasVersoes(String person, int version, int otherVersion, String reference) {
        assertThat(views(person, VIEWED).stream()
                        .filter(view -> view.reference().equals(reference))
                        .map(View::of))
                .as(person + "'s views of " + reference)
                .containsExactly(String.valueOf(version), String.valueOf(otherVersion));
    }

    @Então("o registo de auditoria não guarda nenhuma consulta de {person}")
    public void naoGuardaNenhumaConsulta(String person) {
        assertThat(views(person, VIEWED)).as(person + "'s views of a request").isEmpty();
        assertThat(views(person, VIEWED_FILE)).as(person + "'s views of a file").isEmpty();
    }

    // An entry is a line that does not continue the one before it («Passou ao passo …»)
    @Então("o histórico tem um só registo, {string}")
    public void oHistoricoTemUmSoRegisto(String entry) {
        assertThat(lines().stream()
                        .filter(line -> !Boolean.TRUE.equals(line.get("continues")))
                        .map(line -> line.get("text")))
                .containsExactly(entry);
    }

    @Então("o histórico mostra {string}")
    public void oHistoricoMostra(String entry) {
        if (finalValidation.inScenario()) {
            finalValidation.oHistoricoMostra(entry);
            return;
        }
        assertThat(history()).contains(entry);
    }

    @Então("o histórico ainda mostra {string}")
    public void oHistoricoAindaMostra(String entry) {
        assertThat(history()).contains(entry);
    }

    @Então("o histórico ainda mostra {string}, com a mensagem {string}")
    public void oHistoricoAindaMostraComAMensagem(String entry, String message) {
        List<Map<String, Object>> lines = lines();
        assertThat(lines)
                .anySatisfy(
                        line -> assertThat(line).containsEntry("text", entry).containsEntry("message", message));
    }

    // The API keeps the oldest first
    @Então("o registo mais recente do histórico é {string}")
    public void oRegistoMaisRecenteE(String entry) {
        assertThat(history().get(newestEntry())).isEqualTo(entry);
    }

    // The database's now() is the time of the closing, within the clocks' difference
    @Então("o registo mais recente do histórico é {string}, com a data e a hora do fecho")
    public void oRegistoMaisRecenteEComAHoraDoFecho(String entry) {
        oRegistoMaisRecenteE(entry);
        String at = lastOpened().getList("history.at", String.class).get(newestEntry());
        assertThat(OffsetDateTime.parse(at).toInstant())
                .as("the date and time of " + entry)
                .isBetween(closedFrom.minusSeconds(1), closedTo.plusSeconds(1));
    }

    // The line of the newest entry: the last that does not continue the entry before it
    private int newestEntry() {
        List<Boolean> continues = lastOpened().getList("history.continues", Boolean.class);
        for (int k = continues.size() - 1; k >= 0; k--) {
            if (!continues.get(k)) {
                return k;
            }
        }
        throw new AssertionError("a history with an entry");
    }

    @Então("{person} não vê o histórico nem os passos do pedido")
    public void naoVeOHistoricoNemOsPassos(String person) {
        assertThat(lastOpened().getList("history"))
                .as("the history " + person + " gets")
                .isEmpty();
        assertThat(lastOpened().getList("path"))
                .as("the path " + person + " gets")
                .isEmpty();
    }

    @Então("{person} vê o estado «{}»")
    public void veOEstado(String person, String state) {
        assertThat(lastOpened().getString("state"))
                .as("the state " + person + " sees")
                .isEqualTo(state);
    }

    // The API keeps the oldest first
    @Então("as mudanças de estado {string}, da mais recente para a mais antiga, cada uma com a data e a hora")
    public void asMudancasDeEstado(String changes) {
        List<String> expected = new ArrayList<>(List.of(changes.split("; ")));
        Collections.reverse(expected);
        assertThat(lastOpened().getList("stateChanges.text", String.class)).containsExactlyElementsOf(expected);
        assertThat(lastOpened().getList("stateChanges.at", String.class))
                .as("the date and time of each change")
                .allSatisfy(at -> assertThat(OffsetDateTime.parse(at)).isNotNull());
    }

    // What happened to the request, as the outline's examples say it, through the steps that do it
    @Dado("(que )o pedido {string} foi {}")
    public void oPedidoFoi(String reference, String happened) {
        Matcher by;
        if ((by = by("aprovado por (.+)", happened)) != null) {
            aprovouOPedido(by.group(1), reference);
        } else if ((by = by("devolvido por (.+) e reenviado por (.+)", happened)) != null) {
            devolveuOPedido(by.group(1), reference, RETURNED_FOR, MESSAGE);
            corrigiuEReenviou(by.group(2), "Regresso", "09/11/2026 19:10", 2);
        } else if ((by = by("devolvido por (.+)", happened)) != null) {
            devolveuOPedido(by.group(1), reference, RETURNED_FOR, MESSAGE);
        } else if ((by = by("rejeitado por (.+)", happened)) != null) {
            review.takesTheRequest(by.group(1), reference);
            rejections.rejectedTheRequest(by.group(1), reference, REJECTED_FOR, MESSAGE);
        } else if ((by = by("fechado por (.+)", happened)) != null) {
            approvedUpToTheFinalStep(reference);
            validouEFechouOPedido(by.group(1), reference);
        } else if ("aprovado em todos os passos".equals(happened)) {
            approvedUpToTheFinalStep(reference);
            oAprovouNoPasso(candidateOfTheOpenTask(reference), FINAL_STEP);
        } else {
            throw new AssertionError("No step for «" + happened + "»");
        }
    }

    @Dado("(que ){person} desfez a devolução")
    public void desfezADevolucao(String person) {
        review.undidHisDecision(person);
    }

    private static Matcher by(String pattern, String happened) {
        Matcher matcher = Pattern.compile(pattern).matcher(happened);
        return matcher.matches() ? matcher : null;
    }

    // The Background's path, approved by whoever may decide each step, until the final validation
    private void approvedUpToTheFinalStep(String reference) {
        aprovouOPedido(candidateOfTheOpenTask(reference), reference);
        oAprovouNoPasso(candidateOfTheOpenTask(reference), FINANCIAL_STEP);
    }

    // Who may decide the step the request waits at: the first of the open task's candidates, by name
    private String candidateOfTheOpenTask(String reference) {
        return jdbc.sql("""
                        select u.name from engine.task t
                        join engine.procedure p on p.id = t.procedure
                        join engine.task_candidate c on c.task = t.id
                        join identity.app_user u on u.id = c.person
                        where p.reference = :reference and t.completed_at is null
                        order by u.name limit 1""").param("reference", reference).query(String.class).single();
    }

    private void abreOFicheiro(String person, String filename, String reference) {
        review.opensTheFile(person, filename, reference);
        assertThat(review.lastResponse().statusCode())
                .as(person + " opens " + filename)
                .isEqualTo(200);
    }

    /** A view in the audit log: of which request, of what (a version, or a file's id), when and by whom. */
    private record View(
            String reference, String of, String filename, Instant at, String role, String name, String jobTitle) {}

    // The person's views with this action, the oldest first
    private List<View> views(String person, String action) {
        return jdbc.sql("""
                        select p.reference, a.actor_role, a.at,
                               coalesce(a.details ->> 'version', a.details ->> 'file') as of,
                               a.details ->> 'filename' as filename,
                               a.details ->> 'name' as name, a.details ->> 'jobTitle' as job_title
                        from engine.audit_entry a join engine.procedure p on p.id = a.procedure
                        where a.action = :action and a.actor = :actor
                        order by a.id""")
                .param("action", action)
                .param("actor", organization.id(person))
                .query((row, n) -> new View(
                        row.getString("reference"),
                        row.getString("of"),
                        row.getString("filename"),
                        row.getObject("at", OffsetDateTime.class).toInstant(),
                        row.getString("actor_role"),
                        row.getString("name"),
                        row.getString("job_title")))
                .list();
    }

    // The first opening's time: stamped after the database's clock read before it, and before the one
    // read between the two, so the second opening's time fails. The name and job title are the
    // person's at the time, as the history keeps them.
    private void assertTheFirst(View view, String person) {
        assertThat(view.at())
                .as("the date and time of the first opening")
                .isAfterOrEqualTo(firstFrom)
                .isBefore(secondFrom);
        assertThat(view.role()).isEqualTo("reviewer");
        assertThat(view.name()).isEqualTo(person);
        assertThat(view.jobTitle()).isNotBlank();
    }

    /** The request as the last «abre o pedido» got it. */
    JsonPath lastOpened() {
        assertThat(opened).as("a request opened").isNotNull();
        return opened;
    }

    private void resubmit(String person, Map<String, String> corrections, List<String> files, int version) {
        requests.resubmit(person, corrections, files, version);
        review.reopened(requests.waitingAt(), requests.task());
    }

    private List<String> history() {
        return lastOpened().getList("history.text", String.class);
    }

    private List<Map<String, Object>> lines() {
        return lastOpened().getList("history");
    }

    // The same table, with the headers the English steps know
    private static DataTable english(DataTable table) {
        List<List<String>> rows = new ArrayList<>();
        for (int r = 0; r < table.height(); r++) {
            List<String> row = new ArrayList<>();
            for (String cell : table.row(r)) {
                row.add(r == 0 ? HEADERS.getOrDefault(cell, cell) : cell);
            }
            rows.add(row);
        }
        return DataTable.create(rows, table.getTableConverter());
    }
}
