package io.github.defiro.engine.internal;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Runs the engine's timed jobs, such as {@link PendingDocumentSweep}. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class EngineScheduling {}
