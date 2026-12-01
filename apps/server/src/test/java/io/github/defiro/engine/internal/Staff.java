package io.github.defiro.engine.internal;

import io.github.defiro.FakeEntraId;
import io.github.defiro.FakeEntraId.Account;
import io.github.defiro.identity.Person;
import java.util.List;
import java.util.UUID;

/**
 * TEST ONLY. The people of the Engine's tests: accounts of the fake Entra ID, which the tests'
 * {@link io.github.defiro.identity.Members} gives the Engine, so they are candidates of the tasks
 * created after they join. Their ids are uuids, as UC13's tables keep people.
 */
final class Staff {

    private Staff() {}

    /** Someone joins the organization, in a unit and groups (by name), and signs in as this person. */
    static Person join(String name, String unit, String jobTitle, String... groups) {
        Account account = new Account(name, unit, jobTitle, null, null, List.of(groups));
        FakeEntraId.instance().save(account);
        return account.person();
    }

    /** The person's id in defiro. */
    static UUID id(Person person) {
        return PersonIds.of(person);
    }
}
