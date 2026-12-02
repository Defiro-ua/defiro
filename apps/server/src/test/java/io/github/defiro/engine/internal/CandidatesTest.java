package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import io.github.defiro.identity.Person;
import io.github.defiro.plugin.AssigneeRule;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CandidatesTest {

    static final String HEADS = "id-chefias";
    static final String TRAINING = "id-rh-formacao";

    // Ana makes the request; Rui and Segunda are heads of her unit, and someone else heads another
    final Person ana = named("ana", "Divisão de Obras Municipais");
    final Person rui = named("rui", "Divisão de Obras Municipais", HEADS);
    final Person segunda = named("segunda", "Divisão de Obras Municipais", HEADS);
    final Person headOfAnotherUnit = named("other", "Modernização Administrativa", HEADS);
    final List<Person> people = List.of(ana, rui, segunda, headOfAnotherUnit);

    final Candidates candidates = new Candidates(
            name -> Optional.ofNullable(
                    Map.of("Chefias", HEADS, "RH · Formação", TRAINING).get(name)),
            () -> people);

    @Test
    void aHeadOfTheRequestersUnitIsACandidate() {
        Person rui = person("Divisão de Obras Municipais", HEADS);

        assertThat(candidates.canHandle("Chefias da unidade do requerente", "Divisão de Obras Municipais", rui))
                .isTrue();
    }

    @Test
    void aHeadOfAnotherUnitIsNot() {
        Person headOfAnotherUnit = person("Modernização Administrativa", HEADS);

        assertThat(candidates.canHandle(
                        "Chefias da unidade do requerente", "Divisão de Obras Municipais", headOfAnotherUnit))
                .isFalse();
    }

    @Test
    void someoneOfTheRequestersUnitWhoIsNotAHeadIsNot() {
        Person ana = person("Divisão de Obras Municipais");

        assertThat(candidates.canHandle("Chefias da unidade do requerente", "Divisão de Obras Municipais", ana))
                .isFalse();
    }

    @Test
    void aMemberOfTheGroupIsACandidate() {
        assertThat(candidates.canHandle(
                        "RH · Formação", "Divisão de Obras Municipais", person("Recursos Humanos", TRAINING)))
                .isTrue();
    }

    @Test
    void someoneOutsideTheGroupIsNot() {
        assertThat(candidates.canHandle(
                        "RH · Formação", "Divisão de Obras Municipais", person("Recursos Humanos", HEADS)))
                .isFalse();
    }

    @Test
    void aStepHandledByAUnitHasTheUnitsPeopleAsCandidates() {
        assertThat(candidates.canHandle(
                        "Divisão Financeira", "Divisão de Obras Municipais", person("Divisão Financeira")))
                .isTrue();
        assertThat(candidates.canHandle(
                        "Divisão Financeira", "Divisão de Obras Municipais", person("Divisão de Obras Municipais")))
                .isFalse();
    }

    @Test
    void everyoneMayMakeARequestEveryoneMakes() {
        // Someone in no group at all
        assertThat(candidates.mayRequest("Todos os trabalhadores", person("Divisão de Obras Municipais")))
                .isTrue();
    }

    @Test
    void onlyItsMembersMayMakeARequestAGroupMakes() {
        assertThat(candidates.mayRequest("RH · Formação", person("Recursos Humanos", TRAINING)))
                .isTrue();
        assertThat(candidates.mayRequest("RH · Formação", person("Recursos Humanos", HEADS)))
                .isFalse();
    }

    @Test
    void onlyThePeopleOfTheUnitMayMakeARequestAUnitMakes() {
        assertThat(candidates.mayRequest("Divisão Financeira", person("Divisão Financeira")))
                .isTrue();
        assertThat(candidates.mayRequest("Divisão Financeira", person("Divisão de Obras Municipais")))
                .isFalse();
    }

    @Test
    void aTaskKeepsTheRuleItsCandidatesWereChosenBy() {
        assertThat(candidates.stored(candidates.ruleOf(step("Chefias da unidade do requerente"))))
                .containsExactly(entry("type", "managers-of-requester-unit"));
        assertThat(candidates.stored(candidates.ruleOf(step("RH · Formação"))))
                .containsExactly(entry("type", "group"), entry("groupId", TRAINING));
        assertThat(candidates.stored(candidates.ruleOf(step("Divisão Financeira"))))
                .containsExactly(entry("type", "unit"), entry("unitId", "Divisão Financeira"));
    }

    @Test
    void aStepHandledByAUnitIsGivenToTheUnit() {
        assertThat(candidates.ruleOf(step("Divisão Financeira")))
                .isEqualTo(new AssigneeRule.Unit("Divisão Financeira"));
        assertThat(candidates.ruleOf(step("RH · Formação"))).isEqualTo(new AssigneeRule.Group(TRAINING));
    }

    @Test
    void theCandidatesAreThePeopleWhoCanHandleTheStepWhenTheTaskIsCreated() {
        assertThat(candidates.of(
                        step("Chefias da unidade do requerente"), "Divisão de Obras Municipais", PersonIds.of(ana)))
                .containsExactlyInAnyOrder(PersonIds.of(rui), PersonIds.of(segunda));
    }

    @Test
    void theRequesterIsNeverACandidateOfTheirOwnRequest() {
        // Rui makes a request: he is a head of his own unit, but does not decide it (CPA art. 69)
        assertThat(candidates.of(
                        step("Chefias da unidade do requerente"), "Divisão de Obras Municipais", PersonIds.of(rui)))
                .containsExactly(PersonIds.of(segunda));
    }

    @Test
    void aStepNobodyCanHandleHasNoCandidates() {
        assertThat(candidates.of(step("Divisão Financeira"), "Divisão de Obras Municipais", PersonIds.of(ana)))
                .isEmpty();
    }

    private static Person person(String unit, String... groups) {
        return named("someone", unit, groups);
    }

    private static Person named(String name, String unit, String... groups) {
        return new Person(
                UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)).toString(),
                name,
                "Técnico",
                unit,
                null,
                List.of(groups));
    }

    private static StepSpecification step(String handledBy) {
        return new StepSpecification(
                "passo",
                new PluginRef("review", "0.1.0"),
                "Validação",
                handledBy,
                null,
                List.of(),
                List.of(),
                List.of());
    }
}
