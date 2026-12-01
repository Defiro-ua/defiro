package io.github.defiro;

import io.github.defiro.identity.Members;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgresContainer() {
        // Same version as deploy/compose.yaml
        return new PostgreSQLContainer(DockerImageName.parse("postgres:17"));
    }

    /** The people defiro knows are those of the fake Entra ID's directory (UC01 stand-in, see Members). */
    @Bean
    @Primary
    Members membersOfTheFakeEntraId() {
        return FakeEntraId.instance()::people;
    }
}
