package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.plugin.AssigneeRule;
import io.github.defiro.spec.PluginRef;
import io.github.defiro.spec.StepSpecification;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

// Ana makes the request; Rui and Segunda are heads of her unit, and someone else heads another
@Import(TestcontainersConfiguration.class)
@SpringBootTest
class CandidatesIT {

    static final String WORKS = "Divisão de Obras Municipais";

    @Autowired
    Candidates candidates;

    @Autowired
    Staff staff;

    @Autowired
    JdbcClient jdbc;

    Person ana;
    Person rui;
    Person segunda;
    Person carla;

    @BeforeEach
    void theOrganization() {
        staff.startWithNobody();
        ana = staff.join("Ana Ferreira", WORKS, "Técnica Superior");
        rui = staff.join("Rui Matos", WORKS, "Chefe de Divisão", "Chefias");
        segunda = staff.join("Segunda Chefia", WORKS, "Chefe de Divisão", "Chefias");
        staff.join("Outra Chefia", "Modernização Administrativa", "Chefe de Divisão", "Chefias");
        carla = staff.join("Carla Dias", "Divisão Financeira", "Técnica da Divisão Financeira", "RH · Formação");
    }

    @Test
    void theHeadsOfTheRequestersUnitAreItsCandidatesNotTheHeadsOfOthersNorTheRestOfTheUnit() {
        assertThat(candidatesOf("Chefias da unidade do requerente", ana.id()))
                .containsExactlyInAnyOrder(rui.id(), segunda.id());
    }

    @Test
    void theRequesterIsNeverACandidateOfTheirOwnRequest() {
        // Rui makes a request: he is a head of his own unit, but does not decide it (CPA art. 69)
        assertThat(candidatesOf("Chefias da unidade do requerente", rui.id())).containsExactly(segunda.id());
    }

    @Test
    void theMembersOfTheGroupAreItsCandidates() {
        assertThat(candidatesOf("RH · Formação", ana.id())).containsExactly(carla.id());
    }

    @Test
    void aStepHandledByAUnitHasTheUnitsPeopleAsCandidates() {
        assertThat(candidatesOf("Divisão Financeira", ana.id())).containsExactly(carla.id());
    }

    @Test
    void someoneInactiveIsNotACandidate() {
        staff.deactivate(segunda);

        assertThat(candidatesOf("Chefias da unidade do requerente", ana.id())).containsExactly(rui.id());
    }

    @Test
    void aStepNobodyCanHandleHasNoCandidates() {
        assertThat(candidatesOf("Recursos Humanos", ana.id())).isEmpty();
    }

    @Test
    void aStepHandledByAGroupIsGivenToTheGroupAndOtherwiseToTheUnit() {
        UUID training = jdbc.sql("select id from identity.app_group where name = 'RH · Formação'")
                .query(UUID.class)
                .single();

        assertThat(candidates.ruleOf(step("RH · Formação"))).isEqualTo(new AssigneeRule.Group(training.toString()));
        assertThat(candidates.ruleOf(step("Divisão Financeira")))
                .isEqualTo(new AssigneeRule.Unit("Divisão Financeira"));
    }

    @Test
    void everyoneMayMakeARequestEveryoneMakes() {
        // Ana is in no group at all
        assertThat(candidates.mayRequest(step("Todos os trabalhadores"), ana.id()))
                .isTrue();
    }

    @Test
    void onlyItsMembersMayMakeARequestAGroupMakes() {
        assertThat(candidates.mayRequest(step("RH · Formação"), carla.id())).isTrue();
        assertThat(candidates.mayRequest(step("RH · Formação"), rui.id())).isFalse();
    }

    @Test
    void onlyThePeopleOfTheUnitMayMakeARequestAUnitMakes() {
        assertThat(candidates.mayRequest(step("Divisão Financeira"), carla.id()))
                .isTrue();
        assertThat(candidates.mayRequest(step("Divisão Financeira"), ana.id())).isFalse();
    }

    @Test
    void aTaskKeepsTheRuleItsCandidatesWereChosenBy() {
        assertThat(candidates.stored(candidates.ruleOf(step("Chefias da unidade do requerente"))))
                .containsExactly(entry("type", "managers-of-requester-unit"));
        assertThat(candidates.stored(new AssigneeRule.Group("g-1")))
                .containsExactly(entry("type", "group"), entry("groupId", "g-1"));
        assertThat(candidates.stored(candidates.ruleOf(step("Divisão Financeira"))))
                .containsExactly(entry("type", "unit"), entry("unitId", "Divisão Financeira"));
    }

    // The candidates as Tasks.open chooses them: by the step's rule
    private List<UUID> candidatesOf(String handledBy, UUID requester) {
        return candidates.of(candidates.ruleOf(step(handledBy)), WORKS, requester);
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
