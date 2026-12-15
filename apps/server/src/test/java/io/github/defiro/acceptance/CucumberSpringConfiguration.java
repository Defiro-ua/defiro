package io.github.defiro.acceptance;

import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.spring.CucumberContextConfiguration;
import io.github.defiro.FakeOidcProvider;
import io.github.defiro.TestcontainersConfiguration;
import io.github.defiro.engine.internal.TestClosings;
import io.restassured.RestAssured;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The one Spring context every scenario shares: the whole app on a random port, PostgreSQL in
 * Testcontainers, {@link FakeOidcProvider} as the organization's identity provider, and the web app
 * ({@link WebApp}) for the browser. A scenario may break the Engine's document generation
 * ({@link TestClosings}), which is reset after it. Step definitions go in this package or below it, one sub-package
 * per module, for example {@code acceptance.designer}.
 */
@CucumberContextConfiguration
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({TestcontainersConfiguration.class, WebApp.class, SettableClock.Configuration.class, TestClosings.class})
public class CucumberSpringConfiguration {

    @DynamicPropertySource
    static void signInThroughTheFakeProvider(DynamicPropertyRegistry registry) {
        FakeOidcProvider.register(registry);
        WebApp.register(registry);
    }

    @LocalServerPort
    int port;

    @Autowired
    io.github.defiro.acceptance.SettableClock clock;

    @Autowired
    TestClosings.SwitchableRenderer renderer;

    @Before
    public void pointRestAssuredAtTheApp() {
        RestAssured.port = port;
    }

    @After
    public void resetTheClockAndTheRenderer() {
        clock.reset();
        renderer.reset();
    }
}
