package io.github.defiro.identity.internal;

import io.github.defiro.identity.Members;
import io.github.defiro.identity.Person;
import java.util.List;
import org.springframework.stereotype.Component;

/** TEMPORARY, for UC01 (Daniel): see {@link Members}. */
@Component
class NoMembersYet implements Members {

    @Override
    public List<Person> all() {
        return List.of();
    }
}
