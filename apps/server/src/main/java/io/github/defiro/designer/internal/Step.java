package io.github.defiro.designer.internal;

import io.github.defiro.spec.FieldSpecification;
import io.github.defiro.spec.PluginRef;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One step of a draft's path, as the browser sends it.
 *
 * @param plugin the step type, from the Plugin Registry's catalogue
 * @param handledBy the group or unit that handles the step; for the request, who can make it
 * @param deadline the legal deadline in working days; the request has none
 * @param fields the questions of the step's form: for the request, the request form (UC04); for a
 *     review step, what its reviewer records, such as the amount to reimburse (#92). They are kept
 *     with the questions of each screen together, whatever order they come in (#95)
 */
record Step(
        String id,
        PluginRef plugin,
        String name,
        String handledBy,
        Integer deadline,
        List<String> returnReasons,
        List<String> rejectReasons,
        List<FieldSpecification> fields,
        Boolean seesProtectedFields) {

    Step {
        seesProtectedFields = Boolean.TRUE.equals(seesProtectedFields);
        returnReasons = returnReasons == null ? List.of() : List.copyOf(returnReasons);
        rejectReasons = rejectReasons == null ? List.of() : List.copyOf(rejectReasons);
        fields = fields == null ? List.of() : arranged(fields);
    }

    /** A step that sees the NIF and the IBAN masked, as a step does until the Workflow Manager marks it */
    Step(
            String id,
            PluginRef plugin,
            String name,
            String handledBy,
            Integer deadline,
            List<String> returnReasons,
            List<String> rejectReasons,
            List<FieldSpecification> fields) {
        this(id, plugin, name, handledBy, deadline, returnReasons, rejectReasons, fields, false);
    }

    /**
     * The questions with the questions of each screen together: the screens in the order their title
     * first appears, and the questions of a screen in their order. A question with no screen is a
     * screen of its own and keeps its place. A file, or a draft saved through the API, can have a
     * screen's questions apart; the designer never does.
     */
    static List<FieldSpecification> arranged(List<FieldSpecification> fields) {
        Map<Object, List<FieldSpecification>> screens = new LinkedHashMap<>();
        for (FieldSpecification question : fields) {
            Object screen = question.screen() == null ? new Object() : question.screen();
            screens.computeIfAbsent(screen, any -> new ArrayList<>()).add(question);
        }
        return screens.values().stream().flatMap(List::stream).toList();
    }

    Step withPlugin(PluginRef newPlugin) {
        return new Step(
                id, newPlugin, name, handledBy, deadline, returnReasons, rejectReasons, fields, seesProtectedFields);
    }

    Step withHandledBy(String newHandledBy) {
        return new Step(
                id, plugin, name, newHandledBy, deadline, returnReasons, rejectReasons, fields, seesProtectedFields);
    }

    Step withDeadline(Integer newDeadline) {
        return new Step(
                id, plugin, name, handledBy, newDeadline, returnReasons, rejectReasons, fields, seesProtectedFields);
    }

    Step withReasons(List<String> newReturnReasons, List<String> newRejectReasons) {
        return new Step(
                id, plugin, name, handledBy, deadline, newReturnReasons, newRejectReasons, fields, seesProtectedFields);
    }

    Step withFields(List<FieldSpecification> newFields) {
        return new Step(
                id, plugin, name, handledBy, deadline, returnReasons, rejectReasons, newFields, seesProtectedFields);
    }

    Step withSeesProtectedFields(boolean inFull) {
        return new Step(id, plugin, name, handledBy, deadline, returnReasons, rejectReasons, fields, inFull);
    }
}
