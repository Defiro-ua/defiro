package io.github.defiro.acceptance.engine;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Files a requester attaches in the scenarios (UC15): small, but each what its kind starts with. */
final class SampleFiles {

    private SampleFiles() {}

    static byte[] pdf() {
        return "%PDF-1.7\n% defiro\n".getBytes(StandardCharsets.UTF_8);
    }

    static byte[] jpeg() {
        return new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F'};
    }

    static byte[] png() {
        return new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D};
    }

    /** A Word document, which is a ZIP file */
    static byte[] word() {
        return new byte[] {'P', 'K', 0x03, 0x04, 0x14, 0, 0x06, 0};
    }

    /** A PDF of this many megabytes */
    static byte[] pdfOf(int megabytes) {
        byte[] pdf = pdf();
        byte[] file = Arrays.copyOf(pdf, megabytes * 1024 * 1024);
        Arrays.fill(file, pdf.length, file.length, (byte) ' ');
        return file;
    }

    /** As its name says */
    static byte[] named(String filename) {
        if (filename.endsWith(".jpg") || filename.endsWith(".jpeg")) {
            return jpeg();
        }
        return filename.endsWith(".png") ? png() : pdf();
    }
}
