package io.github.defiro.identity;

import java.util.List;

/**
 * The people of the organization, as the Engine needs them to give a task to specific people when
 * it creates the task («resolves assignees» in the architecture): who is in each group and unit.
 *
 * <p>TEMPORARY, for UC01 (Daniel): Entra ID's tokens only say who signs in, so defiro does not know
 * the others yet. With UC01's {@code identity.app_user} and {@code identity.group_member}, this
 * reads them there. Until then nobody is known outside the tests, which fill it from their fake
 * identity provider.
 */
public interface Members {

    /** Everyone defiro knows, with their unit and the ids of their groups. */
    List<Person> all();
}
