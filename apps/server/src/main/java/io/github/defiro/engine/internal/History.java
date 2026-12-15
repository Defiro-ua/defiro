package io.github.defiro.engine.internal;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * The history of a request as people read it, one sentence per entry, with the name and job title
 * the person had at the time. The texts are the prototype's. The history screen is UC25 (Bernardo).
 */
final class History {

    /** The requester corrected the request and sent it again: a new version of its data (UC20). */
    static final String RESUBMITTED = "resubmitted";

    private History() {}

    /**
     * An entry, with the reviewer's message when it returned or rejected the request, or null, and
     * the answers an approval gave to its step's questions (#102), or none.
     */
    record Line(OffsetDateTime at, String text, String message, List<StepAnswers.Shown> answers) {

        Line(OffsetDateTime at, String text, String message) {
            this(at, text, message, List.of());
        }

        /** The line without the answers: the requester does not see them while the request goes on. */
        Line withoutAnswers() {
            return answers.isEmpty() ? this : new Line(at, text, message);
        }
    }

    /**
     * The lines of an entry: one, and a second for a decision that took the request to a step to be
     * reviewed («Passou ao passo …»).
     */
    static List<Line> of(AuditLog.Entry entry) {
        Line line = new Line(
                entry.at(), text(entry), (String) entry.details().get(Decisions.MESSAGE), answers(entry.details()));
        Object next = entry.details().get(Decisions.NEXT_STEP);
        // A failed attempt names the step it could not reach, and did not move there
        if (next == null || Failures.FAILED.equals(entry.action())) {
            return List.of(line);
        }
        String moved = "Passou ao passo «" + next + "», com " + entry.details().get(Decisions.HANDLED_BY);
        return List.of(line, new Line(entry.at(), moved, null));
    }

    // As the approval kept them: label, type and value
    private static List<StepAnswers.Shown> answers(Map<String, Object> details) {
        if (!(details.get(Decisions.ANSWERS) instanceof List<?> answers)) {
            return List.of();
        }
        return answers.stream()
                .map(answer -> (Map<?, ?>) answer)
                .map(answer -> new StepAnswers.Shown(
                        (String) answer.get("label"), (String) answer.get("type"), answer.get("value")))
                .toList();
    }

    // «One reason; another», as in the prototype
    private static String reasons(Map<String, Object> details) {
        return String.join("; ", Decisions.reasonsOf(details));
    }

    // An entry from before UC18 has no decision: only approvals could be undone
    private static String undone(Object decision) {
        return switch (String.valueOf(decision)) {
            case "returned" -> "a devolução";
            case "rejected" -> "a rejeição";
            default -> "a aprovação";
        };
    }

    // «com 1 nota», «com 2 notas», as in the prototype; nothing with none
    private static String withNotes(Map<String, Object> details) {
        int n = details.get(Decisions.SENT_NOTES) instanceof Number count ? count.intValue() : 0;
        if (n == 0) {
            return "";
        }
        return n == 1 ? " com 1 nota" : " com " + n + " notas";
    }

    private static String text(AuditLog.Entry entry) {
        Map<String, Object> details = entry.details();
        String who = entry.who();
        return switch (entry.action()) {
            case "submitted" -> who + ", submeteu o pedido";
            case RESUBMITTED -> who + ", corrigiu e reenviou o pedido (versão " + details.get("version") + ")";
            case "approved" -> who + ", aprovou o passo «" + details.get("step") + "»" + withNotes(details);
            case "returned" -> who + ", devolveu para correção: " + reasons(details) + withNotes(details);
            case "rejected" -> who + ", rejeitou o pedido: " + reasons(details) + withNotes(details);
            case Closings.CLOSED ->
                who + ", validou e fechou o procedimento" + withNotes(details)
                        + (Boolean.TRUE.equals(details.get(Closings.DATES_ACCEPTED))
                                ? ", aceitando as datas do certificado como estão"
                                : "");
            case Closings.GENERATED -> "Documento gerado: " + details.get(Closings.DOCUMENT);
            case Decisions.TAKEN -> who + ", aceitou a tarefa «" + details.get("step") + "»";
            case Decisions.RELEASED -> who + ", libertou a tarefa «" + details.get("step") + "»";
            case Failures.FAILED ->
                who + ", não conseguiu passar o pedido ao passo «" + details.get(Decisions.NEXT_STEP)
                        + "»: ninguém o pode tratar (" + details.get(Decisions.HANDLED_BY) + ")";
            case Decisions.UNDONE ->
                who + ", desfez " + undone(details.get(Decisions.DECISION)) + " do passo «" + details.get("step") + "»";
            default -> who + ", " + entry.action();
        };
    }
}
