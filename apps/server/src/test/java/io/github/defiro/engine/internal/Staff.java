package io.github.defiro.engine.internal;

import io.github.defiro.TestPeople;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * TEST ONLY. The people of the Engine's tests, in the {@code identity} schema as UC01 keeps them, so
 * they are the candidates of the tasks created after they join.
 */
@Component
class Staff {

    private final TestPeople people;

    Staff(JdbcClient jdbc) {
        this.people = new TestPeople(jdbc);
    }

    /** Nobody works in the organization: each test starts so. */
    void startWithNobody() {
        people.clear();
    }

    /** Someone joins the organization, in a unit and groups (by name). */
    Person join(String name, String unit, String jobTitle, String... groups) {
        UUID person = people.register(name, null, unit, jobTitle, null);
        for (String group : groups) {
            people.join(person, people.group(group));
        }
        return new Person(person, name, jobTitle);
    }

    /** The person leaves the group with this name. */
    void leave(Person person, String group) {
        people.leave(person.id(), people.group(group));
    }

    /** defiro makes the person inactive: they can no longer sign in. */
    void deactivate(Person person) {
        people.deactivate(person.id());
    }
}
