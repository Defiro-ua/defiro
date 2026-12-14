package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.entry;

import io.github.defiro.spec.FieldSpecification;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AnswersTest {

    // Part of the form of «Ajudas de custo», with the prototype's field ids
    static final List<FieldSpecification> FORM = List.of(
            new FieldSpecification(
                    "motivo",
                    "Motivo",
                    FieldSpecification.SINGLE_CHOICE,
                    true,
                    List.of("Formação", "Reunião", "Serviço externo")),
            new FieldSpecification("destino", "Destino", "short-text", true, List.of()),
            new FieldSpecification("desc", "Descrição", "long-text", false, List.of()),
            on("Datas", "partida", "Partida", "date-time", true, null),
            on("Datas", "regresso", "Regresso", "date-time", true, "partida"),
            new FieldSpecification("certIni", "Início do certificado", "date", true, List.of()),
            new FieldSpecification("km", "Quilómetros", "number", false, List.of()),
            new FieldSpecification("viatura", "Viatura própria", "yes-no", false, List.of()),
            new FieldSpecification("outros", "Outros documentos", "files", false, List.of()),
            new FieldSpecification("nif", "NIF", "nif", true, List.of()),
            new FieldSpecification("iban", "IBAN", "iban", true, List.of()));

    @Test
    void theAnswersAreKeptByFieldIdWithTypedValues() {
        assertThat(Answers.checked(FORM, complete()))
                .containsExactly(
                        entry("motivo", "Formação"),
                        entry("destino", "Lisboa"),
                        entry("desc", "Curso de contratação pública"),
                        entry("partida", "2026-11-08T07:30"),
                        entry("regresso", "2026-11-10T19:40"),
                        entry("certIni", "2026-11-08"),
                        entry("km", 312),
                        entry("viatura", true),
                        entry("outros", null),
                        entry("nif", "234567414"),
                        entry("iban", "PT50003500001234567890163"));
    }

    @Test
    void anOptionalFieldLeftEmptyIsKeptEmpty() {
        Map<String, Object> answers = complete();
        answers.remove("desc");
        answers.put("km", null);

        assertThat(Answers.checked(FORM, answers)).containsEntry("desc", null).containsEntry("km", null);
    }

    @Test
    void textIsKeptWithoutTheSpacesAroundIt() {
        Map<String, Object> answers = complete();
        answers.put("destino", "  Lisboa ");

        assertThat(Answers.checked(FORM, answers)).containsEntry("destino", "Lisboa");
    }

    @Test
    void aNoIsAnAnswer() {
        Map<String, Object> answers = complete();
        answers.put("viatura", false);

        assertThat(Answers.checked(FORM, answers)).containsEntry("viatura", false);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            partida | Indique a data e a hora de partida.
            certIni | Indique a data de início do certificado.
            motivo  | Escolha uma opção em «Motivo».
            destino | Preencha «Destino».
            """)
    void aRequiredFieldLeftEmptyIsPointedOut(String field, String message) {
        Map<String, Object> answers = complete();
        answers.remove(field);

        assertThat(problems(answers)).containsExactly(entry(field, message));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            nif  | ''                         | Indique o NIF.
            nif  | 12345678                   | O NIF tem 9 algarismos.
            nif  | 2345674140                 | O NIF tem 9 algarismos.
            nif  | 23456741A                  | O NIF tem 9 algarismos.
            nif  | 234567418                  | O NIF não é válido. Confirme os algarismos.
            nif  | 000000000                  | O NIF não é válido. Confirme os algarismos.
            iban | ''                         | Indique o IBAN.
            iban | PT5000350000123456789016   | O IBAN português começa por PT50 e tem 25 caracteres.
            iban | ES50003500001234567890163  | O IBAN português começa por PT50 e tem 25 caracteres.
            iban | PT51003500001234567890163  | O IBAN português começa por PT50 e tem 25 caracteres.
            iban | PT50003500001234567890154  | O IBAN não é válido. Confirme os algarismos.
            """)
    void aNifOrAnIbanThatIsNotRightIsPointedOut(String field, String answer, String message) {
        Map<String, Object> answers = complete();
        answers.put(field, answer);

        assertThat(problems(answers)).containsExactly(entry(field, message));
    }

    // UC04, #95: the end of a period names its start, and can be at the same moment but not before it
    @Test
    void aPeriodDoesNotEndBeforeItStarts() {
        Map<String, Object> answers = complete();
        answers.put("regresso", "2026-11-08T07:29");
        assertThat(problems(answers)).containsExactly(entry("regresso", "«Regresso» não pode ser antes de «Partida»."));

        answers.put("regresso", "2026-11-08T07:30");
        assertThat(Answers.checked(FORM, answers)).containsEntry("regresso", "2026-11-08T07:30");
    }

    @Test
    void aPeriodOfDaysCanEndOnTheDayItStarts() {
        List<FieldSpecification> form = List.of(
                on("Férias", "a", "Primeiro dia", "date", true, null),
                on("Férias", "b", "Último dia", "date", true, "a"));

        assertThat(problems(form, Map.of("a", "2026-11-09", "b", "2026-11-08")))
                .containsExactly(entry("b", "«Último dia» não pode ser antes de «Primeiro dia»."));
        assertThat(Answers.checked(form, Map.of("a", "2026-11-09", "b", "2026-11-09")))
                .containsEntry("b", "2026-11-09");
    }

    // The rule is the form's, whatever the ids of its questions
    @Test
    void twoDatesThatAreNotAPeriodCanComeInAnyOrder() {
        List<FieldSpecification> form = List.of(
                new FieldSpecification("partida", "Partida", "date-time", true, List.of()),
                new FieldSpecification("regresso", "Regresso", "date-time", true, List.of()));
        Map<String, Object> answers = Map.of("partida", "2026-11-10T19:40", "regresso", "2026-11-08T07:30");

        assertThat(Answers.checked(form, answers)).containsAllEntriesOf(answers);
    }

    // UC13, criterion 5: a question another one depends on must be answered too
    @Test
    void theStartOfAPeriodIsNeededWhenItsEndIs() {
        assertThat(problems(period(false, true), Map.of("b", "2026-11-08")))
                .containsExactly(entry("a", "Indique a data de início."));
        assertThat(Answers.checked(period(false, false), Map.of())).containsEntry("a", null);
    }

    @Test
    void aDepartureThatIsWrongIsPointedOutAlone() {
        Map<String, Object> answers = complete();
        answers.put("partida", "2026-02-31T07:30");
        answers.put("regresso", "2026-02-01T07:30");

        assertThat(problems(answers)).containsExactly(entry("partida", "A data de partida não é possível."));
    }

    @Test
    void anIbanIsKeptInCapitalsWithoutSpaces() {
        Map<String, Object> answers = complete();
        answers.put("iban", "pt50 0035 0000 1234 5678 9016 3");

        assertThat(Answers.checked(FORM, answers)).containsEntry("iban", "PT50003500001234567890163");
    }

    @Test
    void aBlankTextIsEmpty() {
        Map<String, Object> answers = complete();
        answers.put("destino", "   ");

        assertThat(problems(answers)).containsExactly(entry("destino", "Preencha «Destino»."));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            partida | 2026-02-31T07:30 | A data de partida não é possível.
            partida | 08/11/2026 07:30 | A data de partida não é possível.
            certIni | 2026-13-01       | A data de início do certificado não é possível.
            motivo  | Passeio          | Escolha uma das opções de «Motivo».
            """)
    void anAnswerThatIsNotOfItsFieldsTypeIsPointedOut(String field, String answer, String message) {
        Map<String, Object> answers = complete();
        answers.put(field, answer);

        assertThat(problems(answers)).containsExactly(entry(field, message));
    }

    @Test
    void aNumberMustBeANumber() {
        Map<String, Object> answers = complete();
        answers.put("km", "trezentos");

        assertThat(problems(answers)).containsExactly(entry("km", "«Quilómetros» tem de ser um número."));
    }

    @Test
    void aYesOrNoMustBeAYesOrNo() {
        Map<String, Object> answers = complete();
        answers.put("viatura", "sim");

        assertThat(problems(answers)).containsExactly(entry("viatura", "Responda sim ou não a «Viatura própria»."));
    }

    @Test
    void textMustBeText() {
        Map<String, Object> answers = complete();
        answers.put("destino", 42);

        assertThat(problems(answers)).containsExactly(entry("destino", "«Destino» tem de ser texto."));
    }

    @Test
    void anAnswerToAFieldThatIsNotInTheFormIsRefused() {
        Map<String, Object> answers = complete();
        answers.put("nome", "Outra Pessoa");

        assertThat(problems(answers)).containsExactly(entry("nome", "Este campo não faz parte do pedido."));
    }

    @Test
    void filesAreNotAnswers() {
        Map<String, Object> answers = complete();
        answers.put("outros", "bilhete.pdf");

        assertThat(problems(answers)).containsExactly(entry("outros", "Este campo não faz parte do pedido."));
    }

    @Test
    void aFilesFieldKeepsTheIdsOfTheFilesAttachedInIt() {
        UUID ticket = UUID.randomUUID();
        UUID invoice = UUID.randomUUID();

        assertThat(Answers.checked(FORM, complete(), Map.of("outros", List.of(ticket, invoice))))
                .containsEntry("outros", List.of(ticket.toString(), invoice.toString()));
    }

    @Test
    void aRequiredFilesFieldNeedsAFile() {
        List<FieldSpecification> form =
                List.of(new FieldSpecification("certificado", "Certificado de presença", "files", true, List.of()));

        assertThat(catchThrowableOfType(InvalidAnswersException.class, () -> Answers.checked(form, Map.of()))
                        .fields())
                .containsExactly(entry("certificado", "Junte um ficheiro em «Certificado de presença»."));
        assertThat(Answers.checked(form, Map.of(), Map.of("certificado", List.of(UUID.randomUUID()))))
                .containsKey("certificado");
    }

    @Test
    void everyMistakeIsPointedOutAtOnce() {
        Map<String, Object> answers = complete();
        answers.remove("destino");
        answers.put("partida", "2026-02-31T07:30");

        assertThat(problems(answers)).containsOnlyKeys("destino", "partida");
    }

    @Test
    void aLabelThatStartsWithAnAcronymKeepsItInTheMessage() {
        List<FieldSpecification> form = List.of(new FieldSpecification("irs", "IRS", "date", true, List.of()));

        assertThat(catchThrowableOfType(InvalidAnswersException.class, () -> Answers.checked(form, Map.of()))
                        .fields())
                .containsExactly(entry("irs", "Indique a data de IRS."));
    }

    private static Map<String, String> problems(Map<String, Object> answers) {
        return problems(FORM, answers);
    }

    private static Map<String, String> problems(List<FieldSpecification> form, Map<String, Object> answers) {
        return catchThrowableOfType(InvalidAnswersException.class, () -> Answers.checked(form, answers))
                .fields();
    }

    private static List<FieldSpecification> period(boolean startRequired, boolean endRequired) {
        return List.of(
                on("Período", "a", "Início", "date", startRequired, null),
                on("Período", "b", "Fim", "date", endRequired, "a"));
    }

    private static FieldSpecification on(
            String screen, String id, String label, String type, boolean required, String after) {
        return new FieldSpecification(id, label, type, required, List.of(), screen, after);
    }

    private static Map<String, Object> complete() {
        Map<String, Object> answers = new HashMap<>();
        answers.put("motivo", "Formação");
        answers.put("destino", "Lisboa");
        answers.put("desc", "Curso de contratação pública");
        answers.put("partida", "2026-11-08T07:30");
        answers.put("regresso", "2026-11-10T19:40");
        answers.put("certIni", "2026-11-08");
        answers.put("km", 312);
        answers.put("viatura", true);
        // As the form groups them while they are typed
        answers.put("nif", "234 567 414");
        answers.put("iban", "PT50 0035 0000 1234 5678 9016 3");
        return answers;
    }
}
