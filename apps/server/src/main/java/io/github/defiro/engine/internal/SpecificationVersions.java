package io.github.defiro.engine.internal;

import io.github.defiro.engine.deployment.Deployment;
import io.github.defiro.engine.deployment.Publication;
import io.github.defiro.spec.WorkflowSpecification;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** The specification versions in the {@code engine} schema. */
@Repository
class SpecificationVersions implements Deployment {

    /** A version of a workflow, with its number. */
    record Version(int number, WorkflowSpecification specification) {}

    /** A workflow, named by the Designer's draft, at its latest version. */
    record Latest(UUID draft, Version version) {}

    private final JdbcClient jdbc;
    private final JsonMapper json;

    SpecificationVersions(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    @Transactional
    public int deploy(WorkflowSpecification specification, Publication publication) {
        Optional<Integer> existing = jdbc.sql(
                        "select version from engine.specification_version where draft = :draft and revision = :revision")
                .param("draft", publication.draft())
                .param("revision", publication.revision())
                .query(Integer.class)
                .optional();
        if (existing.isPresent()) {
            return existing.get();
        }
        int version = jdbc.sql(
                        "select coalesce(max(version), 0) + 1 from engine.specification_version where draft = :draft")
                .param("draft", publication.draft())
                .query(Integer.class)
                .single();
        jdbc.sql("""
                        insert into engine.specification_version
                            (draft, version, revision, published_by, specification)
                        values (:draft, :version, :revision, :publishedBy, cast(:specification as jsonb))""")
                .param("draft", publication.draft())
                .param("version", version)
                .param("revision", publication.revision())
                .param("publishedBy", publication.publishedBy())
                .param("specification", json.writeValueAsString(specification))
                .update();
        return version;
    }

    @Override
    public Optional<WorkflowSpecification> version(UUID draft, int version) {
        return jdbc.sql(
                        "select specification from engine.specification_version where draft = :draft and version = :version")
                .param("draft", draft)
                .param("version", version)
                .query(String.class)
                .optional()
                .map(stored -> json.readValue(stored, WorkflowSpecification.class));
    }

    /**
     * The workflow's latest version, which a new procedure starts on (UC13).
     *
     * @param draft the Designer's draft, which names the workflow across its versions
     * @return the version, or empty if the workflow was never deployed
     */
    Optional<Version> latest(UUID draft) {
        return jdbc.sql("""
                        select version, specification from engine.specification_version
                        where draft = :draft order by version desc limit 1""")
                .param("draft", draft)
                .query((row, n) -> new Version(
                        row.getInt("version"),
                        json.readValue(row.getString("specification"), WorkflowSpecification.class)))
                .optional();
    }

    /** Every workflow ever deployed, each at its latest version: what «Novo pedido» offers (UC13). */
    List<Latest> latestOfEach() {
        return jdbc.sql("""
                        select distinct on (draft) draft, version, specification from engine.specification_version
                        order by draft, version desc""")
                .query((row, n) -> new Latest(
                        row.getObject("draft", UUID.class),
                        new Version(
                                row.getInt("version"),
                                json.readValue(row.getString("specification"), WorkflowSpecification.class))))
                .list();
    }
}
