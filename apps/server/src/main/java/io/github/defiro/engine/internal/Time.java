package io.github.defiro.engine.internal;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The time where the organization works: a new year of references starts at midnight in Lisbon. */
@Configuration
class Time {

    static final ZoneId LISBON = ZoneId.of("Europe/Lisbon");

    @Bean
    Clock clock() {
        return Clock.system(LISBON);
    }
}
