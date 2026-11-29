package io.github.defiro.acceptance.engine;

import io.github.defiro.DefiroApplication;
import io.github.defiro.FakeEntraId;
import io.github.defiro.FakeEntraId.Account;
import io.github.defiro.TestTokens;
import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.acceptance.Browser;
import io.github.defiro.acceptance.WebApp;
import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.engine.internal.ProcedureSeed;
import io.github.defiro.engine.internal.ProcedureSeed.Submitted;
import io.github.defiro.engine.internal.RequestData.Answer;
import io.github.defiro.engine.internal.RequestData.Requester;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.Transition;
import io.github.defiro.spec.WorkflowSpecification;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * TEST ONLY. Starts defiro on http://localhost:8080 to try UC23 by hand, with the data of its
 * feature file: the fake Entra ID with a sign-in screen to pick who signs in, the «Ajudas de custo»
 * workflow, the closed AC-2026-0098 with its «Ordem de reembolso», and AC-2026-0147 waiting for Joana
 * Pires at «Validação final». Until UC22 exists nothing generates the PDF, so this stores it: the test
 * fixture, or the file given with {@code --pdf=<path>}. AC-2026-0147 gets it too, ready for when Joana
 * closes it. Needs Docker (PostgreSQL in Testcontainers) and the web app built ({@code npm run build}
 * in apps/web). The working directory is apps/server.
 */
public final class TryUc23 {

    private static final String WORKFLOW = "Ajudas de custo";
    private static final String TASKS = "/api/engine/tasks/";
    private static final String PDF = "application/pdf";
    private static final String PLUGIN_VERSION = "0.1.0";

    // The accounts of the feature file's Background
    private static final List<Account> ACCOUNTS = List.of(
            new Account(
                    "Ana Ferreira",
                    "Divisão de Obras Municipais",
                    "Técnica Superior",
                    "Rui Matos",
                    null,
                    List.of("Todos os trabalhadores", "Divisão de Obras Municipais")),
            new Account(
                    "Rui Matos",
                    "Divisão de Obras Municipais",
                    "Chefe de Divisão",
                    "Helena Costa",
                    null,
                    List.of("Todos os trabalhadores", "Chefias", "Divisão de Obras Municipais")),
            new Account(
                    "Carla Dias",
                    "Divisão Financeira",
                    "Técnica da Divisão Financeira",
                    "Rui Matos",
                    null,
                    List.of("Todos os trabalhadores", "Divisão Financeira")),
            new Account(
                    "Joana Pires",
                    "Recursos Humanos",
                    "Técnica de Recursos Humanos",
                    "Rui Matos",
                    null,
                    List.of("Todos os trabalhadores", "Recursos Humanos", "RH · Formação")),
            new Account(
                    "Sofia Almeida",
                    "Modernização Administrativa",
                    "Gestora de workflows",
                    "Rui Matos",
                    "WorkflowManager",
                    List.of("Todos os trabalhadores")));

    private static final List<String[]> PATH = List.of(
            new String[] {"Pedido", "Todos os trabalhadores"},
            new String[] {"Validação da chefia", "Chefias da unidade do requerente"},
            new String[] {"Verificação financeira", "Divisão Financeira"},
            new String[] {"Validação final", "RH · Formação"});

    private static final List<Answer> ANSWERS = List.of(
            new Answer("motivo", "Motivo", "Formação"),
            new Answer("destino", "Destino", "Lisboa"),
            new Answer("desc", "Descrição", "Formação em contratação pública"),
            new Answer("transporte", "Transporte", "Comboio"));

    private TryUc23() {}

    public static void main(String[] args) throws IOException {
        byte[] pdf = pdf(args);
        FakeEntraId entraId = FakeEntraId.instance();
        entraId.directory(ACCOUNTS);

        List<String> properties = new ArrayList<>(List.of(
                "--server.port=8080",
                "--spring.web.resources.add-mappings=false",
                "--spring.security.oauth2.client.registration.entra.client-id=" + FakeEntraId.CLIENT_ID,
                "--spring.security.oauth2.client.registration.entra.client-secret=" + FakeEntraId.CLIENT_SECRET,
                "--spring.security.oauth2.client.registration.entra.scope=openid,profile",
                "--spring.security.oauth2.client.provider.entra.issuer-uri=" + entraId.issuer()));
        List<String> groups = List.of("Todos os trabalhadores", "Chefias", "RH · Formação");
        for (int k = 0; k < groups.size(); k++) {
            properties.add("--defiro.identity.groups[" + k + "].name=" + groups.get(k));
            properties.add("--defiro.identity.groups[" + k + "].id=" + FakeEntraId.groupId(groups.get(k)));
        }
        ConfigurableApplicationContext app = SpringApplication.from(DefiroApplication::main)
                .with(TestcontainersConfiguration.class, TestTokens.TrustedIssuer.class, WebApp.class)
                .run(properties.toArray(String[]::new))
                .getApplicationContext();
        RestAssured.port = 8080;

        Deployment deployment = app.getBean(Deployment.class);
        ProcedureSeed seed = app.getBean(ProcedureSeed.class);
        WorkflowSpecification workflow = workflow();
        UUID draft = UUID.randomUUID();
        int version = deployment.deploy(workflow, new Publication(FakeEntraId.idOf("Sofia Almeida"), draft, 1));

        // AC-2026-0098: approved by Rui Matos and Carla Dias, closed by Joana Pires on 17/10/2026 at 15:30
        UUID task = submit(seed, workflow, draft, version, "AC-2026-0098");
        task = approve("Rui Matos", task);
        task = approve("Carla Dias", task);
        approve("Joana Pires", task);
        seed.closedAt(
                "AC-2026-0098",
                LocalDateTime.of(2026, 10, 17, 15, 30)
                        .atZone(ZoneId.of("Europe/Lisbon"))
                        .toOffsetDateTime());
        seed.generated("AC-2026-0098", "ordem_reembolso_AC-2026-0098.pdf", PDF, pdf);

        // AC-2026-0147: waits for Joana Pires at «Validação final»; its PDF is ready for when she closes it
        task = submit(seed, workflow, draft, version, "AC-2026-0147");
        task = approve("Rui Matos", task);
        approve("Carla Dias", task);
        seed.generated("AC-2026-0147", "ordem_reembolso_AC-2026-0147.pdf", PDF, pdf);

        entraId.showSignInScreen();
        System.out.println("""

                ==================================================================
                 defiro is ready for UC23: open http://localhost:8080 and choose Entrar.
                 Pick who signs in: Ana Ferreira (requester), Joana Pires (closes
                 AC-2026-0147), or Rui Matos, Carla Dias, Sofia Almeida (refused).
                 To change person, use Terminar sessao in the menu under your name.
                 Stop with Ctrl+C. Each start begins again from the same data.
                ==================================================================
                """);
    }

    private static byte[] pdf(String[] args) throws IOException {
        for (String arg : args) {
            if (arg.startsWith("--pdf=")) {
                return Files.readAllBytes(Path.of(arg.substring("--pdf=".length())));
            }
        }
        try (InputStream in = TryUc23.class.getResourceAsStream("/fixtures/ordem_reembolso_AC-2026-0098.pdf")) {
            return in.readAllBytes();
        }
    }

    private static UUID submit(
            ProcedureSeed seed, WorkflowSpecification workflow, UUID draft, int version, String ref) {
        Account ana = FakeEntraId.instance().account("Ana Ferreira");
        Requester requester = new Requester(ana.id(), ana.name(), ana.jobTitle(), ana.unit(), ana.manager());
        Submitted submitted = seed.submit(
                ref,
                draft,
                version,
                workflow.steps().getFirst().id(),
                workflow.steps().get(1),
                requester,
                ANSWERS);
        return submitted.task();
    }

    // As the inbox does: take the task, then approve it. The next step's task, or null once closed.
    private static UUID approve(String person, UUID task) {
        Browser browser = new Browser();
        browser.signIn(person);
        browser.request().post(TASKS + task + "/take");
        Response approved = browser.request().post(TASKS + task + "/approve");
        if (approved.statusCode() != 200) {
            throw new IllegalStateException(person + " could not approve: " + approved.statusCode() + " "
                    + approved.body().asString());
        }
        String next = approved.jsonPath().getString("nextTask");
        return next == null ? null : UUID.fromString(next);
    }

    // As the Designer publishes it (RequestSteps.theWorkflowHasThePath)
    private static WorkflowSpecification workflow() {
        List<StepSpecification> steps = new ArrayList<>();
        for (int k = 0; k < PATH.size(); k++) {
            String plugin = k == 0 ? "submission" : k == PATH.size() - 1 ? "final-validation" : "review";
            steps.add(new StepSpecification(
                    UUID.randomUUID().toString(),
                    new PluginRef(plugin, PLUGIN_VERSION),
                    PATH.get(k)[0],
                    PATH.get(k)[1],
                    null,
                    List.of(),
                    List.of()));
        }
        List<Transition> transitions = new ArrayList<>();
        for (int k = 0; k < steps.size(); k++) {
            String from = steps.get(k).id();
            String next = k + 1 < steps.size() ? steps.get(k + 1).id() : null;
            if (k == 0) {
                transitions.add(new Transition(from, "submitted", next));
                continue;
            }
            transitions.add(new Transition(from, "approved", next));
            transitions.add(new Transition(from, "returned", steps.getFirst().id()));
            transitions.add(new Transition(from, "rejected", null));
        }
        return new WorkflowSpecification(WorkflowSpecification.SCHEMA_VERSION, WORKFLOW, steps, transitions);
    }
}
