package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.defiro.spec.FieldSpecification;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ProtectedFieldsTest {

    // 32 bytes, for these tests only
    static final String KEY = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
    static final String OTHER_KEY = Base64.getEncoder().encodeToString("fedcba9876543210fedcba9876543210".getBytes());

    static final List<FieldSpecification> FORM = List.of(
            new FieldSpecification("destino", "Destino", "short-text", true, List.of()),
            new FieldSpecification("nif", "NIF", "nif", true, List.of()),
            new FieldSpecification("iban", "IBAN", "iban", false, List.of()));

    final ProtectedFields fields = new ProtectedFields(KEY);
    final UUID procedure = UUID.randomUUID();

    final Map<String, Object> answers =
            Map.of("destino", "Lisboa", "nif", "234567414", "iban", "PT50003500001234567890163");

    @Test
    void theNifAndTheIbanAreStoredEncryptedAndTheOtherAnswersAsTheyAre() {
        Map<String, Object> sealed = fields.sealed(procedure, FORM, answers);

        assertThat(sealed.get("destino")).isEqualTo("Lisboa");
        assertThat(sealed.get("nif")).asString().startsWith("enc:v1:").doesNotContain("234567414");
        assertThat(sealed.get("iban")).asString().startsWith("enc:v1:").doesNotContain("1234567890163");
    }

    @Test
    void whatWasEncryptedIsReadBackAsItWasTyped() {
        assertThat(fields.opened(procedure, FORM, fields.sealed(procedure, FORM, answers)))
                .isEqualTo(answers);
    }

    @Test
    void theSameValueIsEncryptedDifferentlyEachTime() {
        assertThat(fields.sealed(procedure, FORM, answers).get("nif"))
                .isNotEqualTo(fields.sealed(procedure, FORM, answers).get("nif"));
    }

    @Test
    void anEmptyAnswerStaysEmpty() {
        Map<String, Object> noIban = new HashMap<>(answers);
        noIban.put("iban", null);

        assertThat(fields.sealed(procedure, FORM, noIban)).containsEntry("iban", null);
    }

    @Test
    void anAnswerStoredBeforeItWasEncryptedIsReadAsItIs() {
        assertThat(fields.opened(procedure, FORM, answers)).isEqualTo(answers);
    }

    @Test
    void aTextAnswerThatLooksEncryptedIsReadAsItWasTyped() {
        Map<String, Object> typed = Map.of("destino", "enc:v1:abc", "nif", "234567414");

        assertThat(fields.opened(procedure, FORM, fields.sealed(procedure, FORM, typed)))
                .isEqualTo(typed);
    }

    // So that a value copied into another request, or under another question, cannot be read there
    @Test
    void aValueIsOnlyReadBackForItsOwnRequestAndQuestion() {
        Map<String, Object> sealed = fields.sealed(procedure, FORM, answers);

        assertThatThrownBy(() -> fields.opened(UUID.randomUUID(), FORM, sealed))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("234567414");
        assertThatThrownBy(() -> fields.opened(procedure, FORM, Map.of("iban", sealed.get("nif"))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anotherKeyCannotReadIt() {
        Map<String, Object> sealed = fields.sealed(procedure, FORM, answers);

        assertThatThrownBy(() -> new ProtectedFields(OTHER_KEY).opened(procedure, FORM, sealed))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("defiro.engine.protected-fields-key");
    }

    @Test
    void maskedANifKeepsItsLastThreeDigitsAndAnIbanItsFirstFourCharactersAndItsLastFiveDigits() {
        assertThat(ProtectedFields.masked("nif", "234567414")).isEqualTo("••• ••• 414");
        assertThat(ProtectedFields.masked("iban", "PT50003500001234567890163")).isEqualTo("PT50 •••• 9016 3");
    }

    @Test
    void onlyTheNifAndTheIbanAreMasked() {
        assertThat(ProtectedFields.masked("short-text", "PT50003500001234567890163"))
                .isEqualTo("PT50003500001234567890163");
        assertThat(ProtectedFields.masked("number", 86.4)).isEqualTo(86.4);
    }

    @Test
    void anEmptyAnswerHasNothingToMask() {
        assertThat(ProtectedFields.masked("nif", null)).isNull();
        assertThat(ProtectedFields.masked("iban", null)).isNull();
    }

    // Nothing the Engine checked is like this, but a value it cannot recognise must not show
    @Test
    void aValueThatIsNotLikeANifOrAnIbanIsHiddenWhole() {
        assertThat(ProtectedFields.masked("nif", "2345")).isEqualTo("•••");
        assertThat(ProtectedFields.masked("nif", 234567414)).isEqualTo("•••");
        assertThat(ProtectedFields.masked("iban", "9016 3")).isEqualTo("•••");
    }

    @Test
    void theEngineDoesNotStartWithoutAKeyOfThirtyTwoBytes() {
        assertThatThrownBy(() -> new ProtectedFields(""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("defiro.engine.protected-fields-key");
        assertThatThrownBy(() -> new ProtectedFields(Base64.getEncoder().encodeToString(new byte[16])))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> new ProtectedFields("not base64!"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("base64");
    }
}
