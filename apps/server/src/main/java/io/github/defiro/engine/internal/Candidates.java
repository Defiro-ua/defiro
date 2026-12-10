package io.github.defiro.engine.internal;

import io.github.defiro.plugin.AssigneeRule;
import io.github.defiro.spec.StepSpecification;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Who may handle a step: the members of the group or the unit that handles it, as the Designer set
 * it. They are chosen when the task is created (UC13's engine.task_candidate), so later changes in
 * the organization do not move it, and the first of them to act decides it. The requester is never
 * one of them: nobody decides their own request (CPA art. 69). Nor is anyone defiro has made
 * inactive.
 *
 * <p>«Chefias da unidade do requerente» is not a group: it is the members of «Chefias» in the
 * requester's unit. Any other name is a group when the organization has one by that name, and
 * otherwise a unit, the {@code department} of the people who work in it.
 *
 * <p>The request step is handled by the people who may make the request (UC05): «Todos os
 * trabalhadores», which is everyone, or a group or a unit.
 */
@Component
class Candidates {

    static final String HEADS_OF_THE_REQUESTERS_UNIT = "Chefias da unidade do requerente";
    static final String HEADS = "Chefias";
    static final String EVERYONE = "Todos os trabalhadores";

    private final OrganizationPeople people;

    Candidates(OrganizationPeople people) {
        this.people = people;
    }

    /** The rule the candidates of the step are chosen by, as the plugin contract has it. */
    AssigneeRule ruleOf(StepSpecification step) {
        if (HEADS_OF_THE_REQUESTERS_UNIT.equals(step.handledBy())) {
            return new AssigneeRule.ManagersOfRequesterUnit();
        }
        return people.groupId(step.handledBy())
                .<AssigneeRule>map(id -> new AssigneeRule.Group(id.toString()))
                .orElseGet(() -> new AssigneeRule.Unit(step.handledBy()));
    }

    /** Whether the person may make the requests of a workflow with this request step. */
    boolean mayRequest(StepSpecification request, UUID person) {
        if (EVERYONE.equals(request.handledBy())) {
            return true;
        }
        return switch (ruleOf(request)) {
            case AssigneeRule.Group(String groupId) ->
                people.inGroup(UUID.fromString(groupId)).contains(person);
            case AssigneeRule.Unit(String unitId) -> people.inUnit(unitId).contains(person);
            // The Designer offers neither for the request step (UC05's GroupOptions.requesters)
            case AssigneeRule.ManagersOfRequesterUnit managers -> false;
            case AssigneeRule.Requester requesters -> false;
        };
    }

    /** The rule, as a task keeps it (UC13's assignee_rule), only to show it. */
    Map<String, Object> stored(AssigneeRule rule) {
        Map<String, Object> stored = new LinkedHashMap<>();
        switch (rule) {
            case AssigneeRule.Group(String groupId) -> {
                stored.put("type", "group");
                stored.put("groupId", groupId);
            }
            case AssigneeRule.Unit(String unitId) -> {
                stored.put("type", "unit");
                stored.put("unitId", unitId);
            }
            case AssigneeRule.ManagersOfRequesterUnit managers -> stored.put("type", "managers-of-requester-unit");
            case AssigneeRule.Requester requester -> stored.put("type", "requester");
        }
        return stored;
    }

    /**
     * The people who may handle a step of this request by its rule, which {@link #ruleOf} gives once
     * and the task keeps.
     */
    List<UUID> of(AssigneeRule rule, String requesterUnit, UUID requester) {
        List<UUID> chosen = switch (rule) {
            case AssigneeRule.ManagersOfRequesterUnit managers -> people.inGroupAndUnit(HEADS, requesterUnit);
            case AssigneeRule.Group(String groupId) -> people.inGroup(UUID.fromString(groupId));
            case AssigneeRule.Unit(String unitId) -> people.inUnit(unitId);
            // ruleOf never gives it: a returned request waits for its requester with no task (UC18, UC20)
            case AssigneeRule.Requester requesters -> throw new IllegalStateException("No step is the requester's");
        };
        return chosen.stream().filter(person -> !person.equals(requester)).toList();
    }
}
