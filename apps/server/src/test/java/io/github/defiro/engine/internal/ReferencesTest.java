package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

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
    void aWorkflowsCodeIsTheInitialsOfItsName(String workflow, String code) {
        assertThat(References.codeOf(workflow)).isEqualTo(code);
    }

    @ParameterizedTest
    @CsvSource({"'·', P", "'  ', P"})
    void aNameWithoutLettersStillHasACode(String workflow, String code) {
        assertThat(References.codeOf(workflow)).isEqualTo(code);
    }
}
