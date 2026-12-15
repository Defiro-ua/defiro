package io.github.defiro.engine.internal;

import java.util.UUID;

/**
 * Someone who acts on a request, as the history and the notes name them: their id in defiro, and
 * their name and job title as {@code identity.app_user} has them now.
 */
record Person(UUID id, String name, String jobTitle) {}
