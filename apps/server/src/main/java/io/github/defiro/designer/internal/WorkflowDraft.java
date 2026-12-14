package io.github.defiro.designer.internal;

import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import io.github.defiro.spec.Transition;
import io.github.defiro.spec.WorkflowSpecification;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A workflow as the Workflow Manager is designing it. The browser changes it and the Designer keeps
 * it; when publishing, the Designer checks it against every rule and turns it into the
 * specification the Engine runs.
 *
 * @param code the start of the references of its requests, such as AC (#95). A draft or a file with
 *     none takes the initials of its name
 */
record WorkflowDraft(String name, String code, List<Step> steps) {

    static final String SUBMISSION = "submission";
    static final String FINAL_VALIDATION = "final-validation";

    /** Words the initials of a name skip: «Ajudas de custo» is AC */
    private static final Set<String> SMALL_WORDS = Set.of(
            "a", "o", "as", "os", "e", "de", "da", "do", "das", "dos", "em", "no", "na", "nos", "nas", "ao", "aos",
            "com", "para", "por");

    private static final int LONGEST_CODE = 4;
    private static final Set<String> DATES = Set.of("date", "date-time");

    private static final int SHORTEST_DEADLINE = 1;
    private static final int LONGEST_DEADLINE = 90;

    WorkflowDraft {
        code = code == null ? initialsOf(name) : code;
        steps = steps == null ? List.of() : List.copyOf(steps);
    }

    WorkflowDraft(String name, List<Step> steps) {
        this(name, null, steps);
    }

    /** A new draft: its path holds the request, which every employee can make. */
    static WorkflowDraft named(String name, PluginRef submission) {
        Step request = new Step(
                UUID.randomUUID().toString(), submission, "Pedido", "Todos os trabalhadores", null, null, null, null);
        return new WorkflowDraft(name, List.of(request));
    }

    /** Older exports can include a deadline on the request, which has no legal deadline. */
    static boolean hasRequestDeadline(StepSpecification step) {
        return step.deadline() != null && isTheRequest(step);
    }

    /**
     * A file edited by hand can mark the request to see the NIF and the IBAN in full, which the
     * Designer never does: the requester always sees their own (pending alterations §2.3).
     */
    static boolean hasRequestMarked(StepSpecification step) {
        return Boolean.TRUE.equals(step.seesProtectedFields()) && isTheRequest(step);
    }

    private static boolean isTheRequest(StepSpecification step) {
        return step.plugin() != null && SUBMISSION.equals(step.plugin().name());
    }

    /**
     * The draft a workflow file describes, without a deadline or the mark on the request: the
     * request's screen asks neither, so the Workflow Manager could not take them out. The
     * transitions are not read: publishing makes them again from the order of the path, so a file
     * cannot send a request anywhere the path does not.
     */
    static WorkflowDraft from(WorkflowSpecification file) {
        List<Step> path = file.steps().stream()
                .map(step -> new Step(
                        step.id(),
                        step.plugin(),
                        step.name(),
                        step.handledBy(),
                        hasRequestDeadline(step) ? null : step.deadline(),
                        step.returnReasons(),
                        step.rejectReasons(),
                        step.fields(),
                        hasRequestMarked(step) ? Boolean.FALSE : step.seesProtectedFields()))
                .toList();
        return new WorkflowDraft(file.name(), file.code(), path);
    }

    /**
     * Every missing or invalid answer, in the order the Workflow Manager meets them.
     *
     * @param groups who can make the request and who can handle a step (UC05)
     */
    List<Problem> problems(Set<PluginRef> catalogue, Groups groups) {
        List<Problem> problems = new ArrayList<>();
        if (isBlank(name)) {
            problems.add(new Problem("name", "Dê um nome ao workflow."));
        }
        problems.addAll(problemsOfCode());
        if (!startsWithTheOnlyRequest()) {
            problems.add(new Problem("steps", "O caminho começa pelo pedido, e só tem um pedido."));
        }
        if (!endsWithTheOnlyFinalValidation()) {
            problems.add(new Problem(
                    "steps", "A validação final fecha o procedimento: só pode haver uma e tem de ser o último passo."));
        }
        for (int k = 0; k < steps.size(); k++) {
            problems.addAll(problemsOfStep(k, catalogue, groups));
        }
        if (!steps.isEmpty()) {
            problems.addAll(problemsOfForm(steps.getFirst().fields()));
        }
        return problems;
    }

    /** The id of a question that another question of the workflow has too, if any (#93). */
    Optional<String> repeatedQuestionId() {
        Set<String> seen = new HashSet<>();
        return steps.stream()
                .flatMap(step -> step.fields().stream())
                .map(FieldSpecification::id)
                .filter(id -> !isBlank(id) && !seen.add(id))
                .findFirst();
    }

    /**
     * Whether a question earlier in the workflow, in its own step or in an earlier one, has the id of
     * question j of step k: each question has an id of its own in the whole workflow, so the designer
     * and the Engine can tell them apart (#93).
     */
    private boolean repeatsAnEarlierId(int k, int j) {
        String id = steps.get(k).fields().get(j).id();
        if (isBlank(id)) {
            return false;
        }
        for (int i = 0; i <= k; i++) {
            List<FieldSpecification> fields = steps.get(i).fields();
            for (int m = 0; m < (i == k ? j : fields.size()); m++) {
                if (id.equals(fields.get(m).id())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The specification of this path. The Workflow Manager decides where an approved request goes
     * by choosing the steps and their order: «approved» (or any other outcome that moves the request
     * on) leads to the next step, or to the end after the last one. In the MVP, «returned» always
     * goes back to the requester, to be corrected (UC18, UC20), and «rejected» ends the procedure.
     */
    WorkflowSpecification specification(Function<PluginRef, List<String>> outcomes) {
        List<StepSpecification> path = steps.stream()
                .map(step -> new StepSpecification(
                        step.id(),
                        step.plugin(),
                        step.name(),
                        step.handledBy(),
                        is(step, SUBMISSION) ? null : step.deadline(),
                        step.returnReasons(),
                        step.rejectReasons(),
                        published(step.fields()),
                        step.seesProtectedFields()))
                .toList();
        List<Transition> transitions = new ArrayList<>();
        String request = steps.getFirst().id();
        for (int k = 0; k < steps.size(); k++) {
            String from = steps.get(k).id();
            String next = k + 1 < steps.size() ? steps.get(k + 1).id() : null;
            for (String outcome : outcomes.apply(steps.get(k).plugin())) {
                String to = switch (outcome) {
                    case "returned" -> request;
                    case "rejected" -> null;
                    default -> next;
                };
                transitions.add(new Transition(from, outcome, to));
            }
        }
        return new WorkflowSpecification(WorkflowSpecification.SCHEMA_VERSION, name, code, path, transitions);
    }

    /**
     * The questions as the request form shows them: a single choice offers the options written, and
     * no other answer type has options, whatever the draft still keeps from an earlier type.
     */
    private static List<FieldSpecification> published(List<FieldSpecification> fields) {
        return fields.stream()
                .map(question -> new FieldSpecification(
                        question.id(),
                        question.label(),
                        question.type(),
                        question.required(),
                        FieldSpecification.SINGLE_CHOICE.equals(question.type())
                                ? question.options().stream()
                                        .filter(option -> !isBlank(option))
                                        .map(String::trim)
                                        .toList()
                                : List.of(),
                        question.screen(),
                        question.after()))
                .toList();
    }

    /**
     * The first letters of the name's words, without the small words, up to four: «Pedido de material
     * de escritório» is PME. A name of one word gives its first two letters: «Férias» is FE.
     */
    static String initialsOf(String name) {
        if (name == null) {
            return "";
        }
        String plain = Normalizer.normalize(name, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT);
        List<String> words = Arrays.stream(plain.split("[^\\p{Alnum}]+"))
                .filter(word -> !word.isEmpty() && Character.isLetter(word.charAt(0)))
                .toList();
        List<String> named = words.stream()
                .filter(word -> !SMALL_WORDS.contains(word.toLowerCase(Locale.ROOT)))
                .toList();
        List<String> chosen = named.isEmpty() ? words : named;
        if (chosen.size() == 1) {
            String letters = chosen.getFirst().replaceAll("[^A-Z]", "");
            return letters.substring(0, Math.min(2, letters.length()));
        }
        return chosen.stream()
                .limit(LONGEST_CODE)
                .map(word -> word.substring(0, 1))
                .collect(Collectors.joining());
    }

    /** A code is 2 to 4 capital letters. With no name there is no code either: the name is what is missing */
    private List<Problem> problemsOfCode() {
        if (isBlank(code) && isBlank(name)) {
            return List.of();
        }
        if (isBlank(code)) {
            return List.of(new Problem("code", "Dê um código ao workflow, de 2 a 4 letras maiúsculas."));
        }
        if (!code.matches("[A-Z]{2,4}")) {
            return List.of(
                    new Problem("code", "O código do workflow tem de ter de 2 a 4 letras maiúsculas, por exemplo AC."));
        }
        return List.of();
    }

    private boolean startsWithTheOnlyRequest() {
        return !steps.isEmpty() && is(steps.getFirst(), SUBMISSION) && count(SUBMISSION) == 1;
    }

    private boolean endsWithTheOnlyFinalValidation() {
        long finals = count(FINAL_VALIDATION);
        return finals == 0 || (finals == 1 && is(steps.getLast(), FINAL_VALIDATION));
    }

    private List<Problem> problemsOfStep(int k, Set<PluginRef> catalogue, Groups groups) {
        Step step = steps.get(k);
        String field = "steps[" + k + "]";
        String stepName = "Passo " + (k + 1) + (isBlank(step.name()) ? "" : " («" + step.name() + "»)");
        String where = stepName + ": ";
        List<Problem> problems = new ArrayList<>();
        if (!catalogue.contains(step.plugin())) {
            problems.add(new Problem(
                    field + ".plugin", where + "o tipo de passo " + step.plugin() + " não está no catálogo."));
        }
        if (isBlank(step.name())) {
            problems.add(new Problem(field + ".name", where + "falta o nome."));
        }
        List<String> offered = is(step, SUBMISSION) ? groups.requesters() : groups.handlers();
        if (isBlank(step.handledBy())) {
            problems.add(new Problem(field + ".handledBy", where + "escolha quem trata."));
        } else if (!offered.contains(step.handledBy())) {
            problems.add(new Problem(
                    field + ".handledBy",
                    where + "«" + step.handledBy() + "» não é um grupo nem uma unidade da organização."));
        }
        if (!is(step, SUBMISSION)) {
            problems.addAll(problemsOfDecision(step, field, where));
        }
        if (is(step, SUBMISSION) && Boolean.TRUE.equals(step.seesProtectedFields())) {
            problems.add(
                    new Problem(
                            field + ".seesProtectedFields",
                            where
                                    + "quem faz o pedido vê sempre o NIF e o IBAN por inteiro, por isso só se marca um passo que trata o pedido."));
        }
        if (k > 0) {
            problems.addAll(problemsOfQuestions(k, field, stepName));
        }
        return problems;
    }

    /** A step that decides on the request needs a legal deadline (UC06) and its reasons. */
    private static List<Problem> problemsOfDecision(Step step, String field, String where) {
        List<Problem> problems = new ArrayList<>();
        if (step.deadline() == null) {
            problems.add(new Problem(field + ".deadline", where + "indique o prazo legal, de 1 a 90 dias úteis."));
        } else if (step.deadline() < SHORTEST_DEADLINE || step.deadline() > LONGEST_DEADLINE) {
            problems.add(new Problem(field + ".deadline", where + "o prazo legal tem de ser de 1 a 90 dias úteis."));
        }
        if (step.returnReasons().isEmpty() && step.rejectReasons().isEmpty()) {
            problems.add(new Problem(
                    field + ".reasons", where + "acrescente pelo menos um motivo para devolver ou rejeitar."));
        }
        problems.addAll(
                unnamed(step.returnReasons(), field + ".returnReasons", where + "dê um nome ao motivo de devolução "));
        problems.addAll(
                unnamed(step.rejectReasons(), field + ".rejectReasons", where + "dê um nome ao motivo de rejeição "));
        return problems;
    }

    /**
     * The request form asks at least one question (UC04, criterion 7). A review step can ask its
     * reviewer questions too, or none (#92).
     */
    private List<Problem> problemsOfForm(List<FieldSpecification> fields) {
        String form = "Formulário do pedido";
        if (fields.isEmpty()) {
            return List.of(
                    new Problem(
                            "steps[0].fields",
                            form
                                    + ": ainda não tem perguntas para quem faz o pedido… crie pelo menos uma pergunta, por exemplo «Material pedido»"));
        }
        return problemsOfQuestions(0, "steps[0]", form);
    }

    /**
     * Each question of a step has a label, an answer type that exists, for a single choice at least
     * two options, and an id no earlier question has.
     *
     * @param step the step's field, such as steps[2]
     * @param form how the messages name the step's form, such as «Passo 3 («Verificação financeira»)»
     */
    private List<Problem> problemsOfQuestions(int k, String step, String form) {
        List<FieldSpecification> fields = steps.get(k).fields();
        List<Problem> problems = new ArrayList<>();
        for (int j = 0; j < fields.size(); j++) {
            FieldSpecification question = fields.get(j);
            String at = step + ".fields[" + j + "]";
            String where = form + ", campo " + (j + 1)
                    + (isBlank(question.label()) ? "" : " («" + question.label() + "»)") + ": ";
            if (isBlank(question.label())) {
                problems.add(new Problem(at + ".label", where + "falta o rótulo."));
            }
            if (question.type() == null || !FieldSpecification.TYPES.contains(question.type())) {
                problems.add(
                        new Problem(at + ".type", where + "o tipo de resposta " + question.type() + " não existe."));
            } else if (FieldSpecification.SINGLE_CHOICE.equals(question.type())
                    && question.options().stream()
                                    .filter(option -> !isBlank(option))
                                    .count()
                            < 2) {
                problems.add(new Problem(at + ".options", where + "faltam opções de resposta (pelo menos duas)."));
            }
            if (question.after() != null && !endsAPeriod(fields, j)) {
                problems.add(
                        new Problem(
                                at + ".after",
                                where
                                        + "o período tem de começar numa data do mesmo tipo, antes deste campo e no mesmo ecrã."));
            }
            if (repeatsAnEarlierId(k, j)) {
                problems.add(new Problem(at + ".id", where + "o id «" + question.id() + "» já é de outra pergunta."));
            }
        }
        return problems;
    }

    /**
     * The end of a period (#95) starts at an earlier date of its own type, on its own screen: so a
     * period is never across screens, and a question with no screen is never part of one.
     */
    private static boolean endsAPeriod(List<FieldSpecification> fields, int j) {
        FieldSpecification end = fields.get(j);
        for (int i = 0; i < j; i++) {
            FieldSpecification start = fields.get(i);
            // A file may leave out an id, a type or a screen: they are missing, never an error of the server
            if (Objects.equals(start.id(), end.after())) {
                return end.type() != null
                        && DATES.contains(end.type())
                        && end.type().equals(start.type())
                        && end.screen() != null
                        && end.screen().equals(start.screen());
            }
        }
        return false;
    }

    /** Reasons are numbered in their own list, so the message says which list. */
    private static List<Problem> unnamed(List<String> reasons, String field, String message) {
        List<Problem> problems = new ArrayList<>();
        for (int j = 0; j < reasons.size(); j++) {
            if (isBlank(reasons.get(j))) {
                problems.add(new Problem(field + "[" + j + "]", message + (j + 1) + "."));
            }
        }
        return problems;
    }

    private long count(String plugin) {
        return steps.stream().filter(step -> is(step, plugin)).count();
    }

    private static boolean is(Step step, String plugin) {
        return step.plugin() != null && plugin.equals(step.plugin().name());
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}
