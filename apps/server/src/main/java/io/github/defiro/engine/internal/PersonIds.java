package io.github.defiro.engine.internal;

import io.github.defiro.identity.Person;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * How the Engine keeps a person: by their id in defiro, a uuid (UC13's tables).
 *
 * <p>TEMPORARY, for UC01 (Daniel): with UC01, a person's id is their {@code identity.app_user} id,
 * and this goes away. Until then it is the token's subject, which is a uuid in the tests; any other
 * subject is turned into a uuid of its own, always the same one.
 */
final class PersonIds {

    private PersonIds() {}

    static UUID of(Person person) {
        return of(person.id());
    }

    static UUID of(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException notAUuid) {
            return UUID.nameUUIDFromBytes(id.getBytes(StandardCharsets.UTF_8));
        }
    }
}
