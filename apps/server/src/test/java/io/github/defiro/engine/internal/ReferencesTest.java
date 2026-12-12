package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.defiro.spec.WorkflowSpecification;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ReferencesTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Ajudas de custo                 | AC
            Requisição de material          | RM
            Férias e faltas                 | FF
            Época especial de exames        | EEE
            Pedido de acesso à rede da CMA  | PARC
            Horas extra (2026)              | HE2
            ajudas de custo                 | AC
            de                              | D
            """)
    void aWorkflowWithNoCodeTakesTheInitialsOfItsName(String workflow, String code) {
        assertThat(References.codeOf(named(workflow, null))).isEqualTo(code);
        assertThat(References.codeOf(named(workflow, " "))).isEqualTo(code);
    }

    @Test
    void aWorkflowsCodeIsTheOneTheDesignerGaveIt() {
        assertThat(References.codeOf(named("Ajudas de custo", "DESL"))).isEqualTo("DESL");
    }

    @ParameterizedTest
    @CsvSource({"'·', P", "'  ', P"})
    void aNameWithoutLettersStillHasACode(String workflow, String code) {
        assertThat(References.codeOf(named(workflow, null))).isEqualTo(code);
    }

    private static WorkflowSpecification named(String name, String code) {
        return new WorkflowSpecification(WorkflowSpecification.SCHEMA_VERSION, name, code, List.of(), List.of());
    }
}
