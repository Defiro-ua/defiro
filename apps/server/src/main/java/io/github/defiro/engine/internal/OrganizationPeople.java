package io.github.defiro.engine.internal;

import java.security.Principal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The people of the organization, read from the {@code identity} schema (UC01). The Engine never
 * writes there. Whoever is signed in is known by their id in defiro, the name of the principal.
 */
@Repository
class OrganizationPeople {

    private final JdbcClient jdbc;

    OrganizationPeople(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Whoever is signed in: identity registered them when they signed in. */
    Person signedIn(Principal principal) {
        return find(UUID.fromString(principal.getName())).orElseThrow();
    }

    Optional<Person> find(UUID id) {
        return jdbc.sql("select id, name, job_title from identity.app_user where id = :id")
                .param("id", id)
                .query((row, number) ->
                        new Person(row.getObject("id", UUID.class), row.getString("name"), row.getString("job_title")))
                .optional();
    }

    /**
     * The person as a request names its requester (UC13): name, job title, unit and «Chefia direta»,
     * the name of their manager, as defiro has them now.
     */
    RequestData.Requester requester(UUID person) {
        return jdbc.sql("""
                        select p.name, p.job_title, p.department, m.name as manager
                        from identity.app_user p
                        left join identity.app_user m on m.id = p.manager_id
                        where p.id = :person""")
                .param("person", person)
                .query((row, number) -> new RequestData.Requester(
                        row.getString("name"),
                        row.getString("job_title"),
                        row.getString("department"),
                        row.getString("manager")))
                .single();
    }

    /** The id of the group with this name, or empty if the organization has no such group. */
    Optional<UUID> groupId(String name) {
        return jdbc.sql("select id from identity.app_group where name = :name")
                .param("name", name)
                .query(UUID.class)
                .optional();
    }

    /** The active members of the group. */
    List<UUID> inGroup(UUID group) {
        return jdbc.sql("""
                        select p.id from identity.app_user p
                        join identity.group_member gm on gm.user_id = p.id
                        where gm.group_id = :group and p.active""").param("group", group).query(UUID.class).list();
    }

    /** The active members of the group with this name who work in the unit. */
    List<UUID> inGroupAndUnit(String group, String unit) {
        return jdbc.sql("""
                        select p.id from identity.app_user p
                        join identity.group_member gm on gm.user_id = p.id
                        join identity.app_group g on g.id = gm.group_id
                        where g.name = :group and p.department = :unit and p.active""")
                .param("group", group)
                .param("unit", unit)
                .query(UUID.class)
                .list();
    }

    /** The active people who work in the unit. */
    List<UUID> inUnit(String unit) {
        return jdbc.sql("select id from identity.app_user where department = :unit and active")
                .param("unit", unit)
                .query(UUID.class)
                .list();
    }
}
