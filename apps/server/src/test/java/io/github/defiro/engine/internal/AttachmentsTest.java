package io.github.defiro.engine.internal;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class AttachmentsTest {

    static final byte[] PDF = "%PDF-1.7 certificado".getBytes(StandardCharsets.UTF_8);
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0};
    // A Word document is a ZIP file
    static final byte[] DOCX = {'P', 'K', 0x03, 0x04, 0, 0};

    @Test
    void aPdfAJpgOrAPngCanBeAttached() {
        assertThat(Attachments.problemOf(PDF)).isNull();
        assertThat(Attachments.problemOf(PNG)).isNull();
        assertThat(Attachments.problemOf(JPEG)).isNull();
    }

    @Test
    void anyOtherKindOfFileCannotWhateverItsNameSays() {
        assertThat(Attachments.problemOf(DOCX)).isEqualTo("não é PDF, JPG nem PNG");
        assertThat(Attachments.problemOf("%PD".getBytes(StandardCharsets.UTF_8)))
                .isEqualTo("não é PDF, JPG nem PNG");
    }

    @Test
    void anEmptyFileCannot() {
        assertThat(Attachments.problemOf(new byte[0])).isEqualTo("está vazio");
    }

    @Test
    void aFileCanHaveUpTo10Mb() {
        byte[] most = new byte[Attachments.MOST_BYTES];
        System.arraycopy(PDF, 0, most, 0, PDF.length);
        byte[] more = new byte[Attachments.MOST_BYTES + 1];
        System.arraycopy(PDF, 0, more, 0, PDF.length);

        assertThat(Attachments.problemOf(most)).isNull();
        assertThat(Attachments.problemOf(more)).isEqualTo("tem mais de 10 MB");
    }

    @Test
    void theNameKeepsNoFoldersNorControlCharacters() {
        assertThat(Attachments.nameOf("C:\\Users\\ana\\certificado.pdf")).isEqualTo("certificado.pdf");
        assertThat(Attachments.nameOf("docs/bilhete comboio.pdf")).isEqualTo("bilhete comboio.pdf");
        assertThat(Attachments.nameOf("fatura\u0000\n.pdf ")).isEqualTo("fatura.pdf");
        assertThat(Attachments.nameOf(null)).isEqualTo("ficheiro");
        assertThat(Attachments.nameOf("  ")).isEqualTo("ficheiro");
    }

    @Test
    void aLongNameIsCutKeepingItsExtension() {
        String name = Attachments.nameOf("a".repeat(300) + ".pdf");

        assertThat(name).hasSize(255).endsWith("a.pdf");
    }
}
