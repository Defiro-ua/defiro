package io.github.defiro.engine.internal;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * TEST ONLY. For the acceptance tests of UC22: a clock a scenario sets («a 22/11/2026») and a
 * renderer a scenario breaks («a geração de documentos está a falhar»), in place of the Engine's
 * own. Each scenario starts with both reset: the system's time and the CMA's renderer.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestClosings {

    @Bean
    @Primary
    SettableClock settableClock() {
        return new SettableClock();
    }

    @Bean
    @Primary
    SwitchableRenderer switchableRenderer(LetterheadOrderRenderer letterhead) {
        return new SwitchableRenderer(letterhead);
    }

    /** The time in Lisbon: the system's, or the one a scenario set. */
    public static final class SettableClock extends Clock {

        private volatile Instant fixed;

        /** From now on, it is always this instant. */
        public void setTo(Instant instant) {
            fixed = instant;
        }

        /** Back to the system's time. */
        public void reset() {
            fixed = null;
        }

        @Override
        public ZoneId getZone() {
            return EngineClock.LISBON;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            Instant at = fixed;
            return at == null ? Clock.system(zone) : Clock.fixed(at, zone);
        }

        @Override
        public Instant instant() {
            Instant at = fixed;
            return at == null ? Instant.now() : at;
        }
    }

    /** The CMA's renderer, counting what it renders, unless a scenario makes it fail. */
    public static final class SwitchableRenderer implements OrderRenderer {

        private final OrderRenderer real;
        private final AtomicInteger rendered = new AtomicInteger();
        private volatile boolean failing;

        SwitchableRenderer(OrderRenderer real) {
            this.real = real;
        }

        /** Every render fails from now on, as when generating documents is down. */
        public void fail() {
            failing = true;
        }

        /** How many orders it rendered since the last reset. */
        public int rendered() {
            return rendered.get();
        }

        /** Renders again, with nothing counted. */
        public void reset() {
            failing = false;
            rendered.set(0);
        }

        @Override
        public byte[] render(LetterheadPdf.Document document) {
            if (failing) {
                throw new IllegalStateException("Generating documents is failing (test)");
            }
            byte[] pdf = real.render(document);
            rendered.incrementAndGet();
            return pdf;
        }
    }
}
