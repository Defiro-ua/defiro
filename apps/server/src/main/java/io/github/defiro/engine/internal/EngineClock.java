package io.github.defiro.engine.internal;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The Engine's time, in Europe/Lisbon: a closing takes its one instant from here. A test replaces it
 * with a {@code @Primary} clock of its own.
 */
@Configuration(proxyBeanMethods = false)
class EngineClock {

    static final ZoneId LISBON = ZoneId.of("Europe/Lisbon");

    @Bean
    Clock clock() {
        return Clock.system(LISBON);
    }
}
