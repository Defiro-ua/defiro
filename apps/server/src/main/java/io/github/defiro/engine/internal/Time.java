package io.github.defiro.engine.internal;

import java.time.Clock;
import java.time.ZoneId;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The time where the organization works: a new year of references starts at midnight in Lisbon, and
 * deadlines count its working days.
 */
@Configuration
class Time {

    static final ZoneId LISBON = ZoneId.of("Europe/Lisbon");

    @Bean
    Clock clock() {
        return Clock.system(LISBON);
    }

    // TODO UC06: the organization's own holidays, such as the municipal holiday, from its calendar.
    // Until then the due dates skip only the weekends and the national holidays.
    @Bean
    WorkingDays workingDays() {
        return new WorkingDays(Set.of());
    }
}
