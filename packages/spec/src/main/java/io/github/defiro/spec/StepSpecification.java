package io.github.defiro.spec;

import java.util.List;

/**
 * One step of a published workflow.
 *
 * @param handledBy the group or unit that handles the step; for the first step, who can request
 * @param deadline the legal deadline in working days, or null for the first step
 * @param returnReasons why the step may return the request to be corrected
 * @param rejectReasons why the step may reject the request for good
 * @param fields the questions of the step's form: for the first step, the request form; for a
 *     review step, what its reviewer records, if anything
 * @param seesProtectedFields whether whoever handles the step sees the NIF and the IBAN in full;
 *     every other step sees them masked, and the requester always sees their own (pending
 *     alterations §2.3), so on the request it changes nothing. False in a specification from
 *     before it, so none shows them in full
 */
public record StepSpecification(
        String id,
        PluginRef plugin,
        String name,
        String handledBy,
        Integer deadline,
        List<String> returnReasons,
        List<String> rejectReasons,
        List<FieldSpecification> fields,
        Boolean seesProtectedFields) {

    public StepSpecification {
        seesProtectedFields = Boolean.TRUE.equals(seesProtectedFields);
        returnReasons = List.copyOf(returnReasons);
        rejectReasons = List.copyOf(rejectReasons);
        fields = fields == null ? List.of() : List.copyOf(fields);
    }

    /** A step that sees the NIF and the IBAN masked, as every step did before they could be shown in full */
    public StepSpecification(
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
}
