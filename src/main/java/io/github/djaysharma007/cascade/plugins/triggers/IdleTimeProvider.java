package io.github.djaysharma007.cascade.plugins.triggers;

/**
 * Abstraction for querying system user idle duration in milliseconds.
 */
public interface IdleTimeProvider {

    /**
     * Returns the duration in milliseconds that the system has been idle (no keyboard or mouse activity).
     */
    long getIdleTimeMillis();
}
