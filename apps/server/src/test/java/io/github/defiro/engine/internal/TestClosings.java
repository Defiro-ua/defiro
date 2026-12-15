package io.github.defiro.engine.internal;

import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * TEST ONLY. For the acceptance tests of UC22: a
 * renderer a scenario breaks («a geração de documentos está a falhar»), in place of the Engine's
 * own. Each scenario starts with both reset: the system's time and the CMA's renderer.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestClosings {

    @Bean
    @Primary
    SwitchableRenderer switchableRenderer(LetterheadOrderRenderer letterhead) {
        return new SwitchableRenderer(letterhead);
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
