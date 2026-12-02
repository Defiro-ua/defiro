package io.github.defiro.engine.internal;

import io.github.defiro.identity.Directory;
import io.github.defiro.identity.Members;
import io.github.defiro.identity.Person;
import io.github.defiro.plugin.AssigneeRule;
import io.github.defiro.spec.StepSpecification;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Who may handle a step: the members of the group or the unit that handles it, as the Designer set
 * it. They are chosen when the task is created (UC13's engine.task_candidate), so later changes in
 * the organization do not move it, and the first of them to act decides it. The requester is never
 * one of them: nobody decides their own request (CPA art. 69).
 *
 * <p>«Chefias da unidade do requerente» is not a group: it is the members of «Chefias» in the
 * requester's unit. Any other name is a group when the directory knows it (UC05, see
 * {@link Directory}), and otherwise a unit, which the token names in {@code department}.
 *
 * <p>The request step is handled by the people who may make the request (UC05): «Todos os
 * trabalhadores», which is everyone, or a group or a unit.
 */
@Component
class Candidates {

    static final String HEADS_OF_THE_REQUESTERS_UNIT = "Chefias da unidade do requerente";
    static final String HEADS = "Chefias";
    static final String EVERYONE = "Todos os trabalhadores";

    private final Directory directory;
    private final Members members;

    Candidates(Directory directory, Members members) {
        this.directory = directory;
        this.members = members;
    }

    /** The rule the candidates of the step are chosen by, as the plugin contract has it. */
    AssigneeRule ruleOf(StepSpecification step) {
        if (HEADS_OF_THE_REQUESTERS_UNIT.equals(step.handledBy())) {
            return new AssigneeRule.ManagersOfRequesterUnit();
        }
        return directory
                .groupId(step.handledBy())
                .<AssigneeRule>map(AssigneeRule.Group::new)
                .orElseGet(() -> new AssigneeRule.Unit(step.handledBy()));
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

    /** The people who may handle the step of this request, never its requester. */
    List<UUID> of(StepSpecification step, String requesterUnit, UUID requester) {
        return members.all().stream()
                .filter(person -> canHandle(step.handledBy(), requesterUnit, person))
                .map(PersonIds::of)
                .filter(person -> !person.equals(requester))
                .distinct()
                .toList();
    }

    /** Whether the person may make a request of a workflow whose request step is handled by these people. */
    boolean mayRequest(String requestedBy, Person person) {
        return EVERYONE.equals(requestedBy) || canHandle(requestedBy, person.unit(), person);
    }

    boolean canHandle(String handledBy, String requesterUnit, Person person) {
        if (HEADS_OF_THE_REQUESTERS_UNIT.equals(handledBy)) {
            return inGroup(HEADS, person)
                    && person.unit() != null
                    && person.unit().equals(requesterUnit);
        }
        return directory
                .groupId(handledBy)
                .map(id -> person.groups().contains(id))
                .orElseGet(() -> Objects.equals(handledBy, person.unit()));
    }

    private boolean inGroup(String name, Person person) {
        return directory.groupId(name).map(person.groups()::contains).orElse(false);
    }
}
