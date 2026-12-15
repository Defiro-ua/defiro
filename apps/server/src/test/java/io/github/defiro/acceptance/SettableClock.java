package io.github.defiro.acceptance;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * TEST ONLY. The app's clock, which a scenario can set to a day of its own, such as «on 22/11/2026».
 * Every scenario starts on the real time.
 */
public class SettableClock extends Clock {

    private static final ZoneId LISBON = ZoneId.of("Europe/Lisbon");

    private volatile Clock now = Clock.system(LISBON);

    /** The app's clock is this one, in the acceptance tests. */
    @TestConfiguration(proxyBeanMethods = false)
    public static class Configuration {

        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }

    /** From now on it is this day, at noon in Lisbon, until the scenario ends. */
    public void setDay(LocalDate day) {
        now = Clock.fixed(day.atTime(LocalTime.NOON).atZone(LISBON).toInstant(), LISBON);
    }

    /** From now on it is this instant, until the scenario ends. */
    public void setTo(Instant instant) {
        now = Clock.fixed(instant, LISBON);
    }

    public void reset() {
        now = Clock.system(LISBON);
    }

    @Override
    public ZoneId getZone() {
        return now.getZone();
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return now.withZone(zone);
    }

    @Override
    public Instant instant() {
        return now.instant();
    }
}
