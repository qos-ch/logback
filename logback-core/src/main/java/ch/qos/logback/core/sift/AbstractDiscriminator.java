/*
 * Logback: the reliable, generic, fast and flexible logging framework.
 * Copyright (C) 1999-2026, QOS.ch. All rights reserved.
 *
 * This program and the accompanying materials are dual-licensed under
 * either the terms of the Eclipse Public License v2.0 as published by
 * the Eclipse Foundation
 *
 *   or (per the licensee's choosing)
 *
 * under the terms of the GNU Lesser General Public License version 2.1
 * as published by the Free Software Foundation.
 */
package ch.qos.logback.core.sift;

import ch.qos.logback.core.spi.ContextAwareBase;
import ch.qos.logback.core.util.BatchedFixedIntervalInvocationGate;
import ch.qos.logback.core.util.Duration;

import static ch.qos.logback.core.CoreConstants.DOT;

/**
 * Base implementation of {@link Discriminator} that provides basic lifecycle
 * management
 *
 * @author Tomasz Nurkiewicz
 * @since 3/29/13, 3:28 PM
 */
public abstract class AbstractDiscriminator<E> extends ContextAwareBase implements Discriminator<E> {

    protected boolean started;
    public void start() {
        started = true;
    }
    public void stop() {
        started = false;
    }
    public boolean isStarted() {
        return started;
    }

    static protected final String DEFAULT_DEFAULT_VALUE = "default";

    /**
     * @since 1.6.11
     */
    protected String defaultValue;

    /**
      @see #setDefaultValue(String)
      @since 1.6.11
     */
    public String getDefaultValue() { return defaultValue; }

    /**
     * <p>The default value is used when the discriminating value is null, empty or has been
     * rejected by the sanitizer.</p>
     *
     * @since 1.6.11
     */
    public void setDefaultValue(String defaultValue) { this.defaultValue = defaultValue; }

    static public final String DEFAULT_FORBIDDEN_CHARACTERS = "/\\:${}[]()|?*+%@,";
    static final String EMPTY_VALUE_WARNING = "%s value [%s] is empty, using default value [%s] instead";
    static protected final String REJECTED_VALUE_WARNING = "%s value [%s] contains forbidden characters, using default value [%s] instead";

    /**
     * Returns the characters that are forbidden in the discriminating value.
     * <p>
     * Subclasses can override this method to implement additional validation logic.
     * </p>
     *
     * @return a string containing all forbidden characters
     * @since 1.6.11
     */
    protected String getForbiddenCharacters() {
        return DEFAULT_FORBIDDEN_CHARACTERS;
    }

    /**
     * Limits how often rejected-value warnings are emitted on the hot path.
     */
    protected final BatchedFixedIntervalInvocationGate invocationGate =
            new BatchedFixedIntervalInvocationGate(4, Duration.buildByMinutes(10));


    /**
     * Returns the name of the discriminator. This name is used in log messages.
     * @return the name of the discriminator
     * @since 1.6.11
     */
    protected String getDiscriminatorName() {
        return "Discriminator";
    }

    /**
     * Returns the value unchanged if it is safe as a file-name segment, and
     * {@code null} otherwise.
     * <p>
     * A value is rejected if it is empty, if it fails
     * {@link #secondaryValidation(String, long) secondary validation}, if it contains a
     * control character, if it contains any of the characters returned by
     * {@link #getForbiddenCharacters()}, by default
     * {@link #DEFAULT_FORBIDDEN_CHARACTERS}, or if it contains a character pair banned
     * by {@link #twoCharacterBan(char, char)}, by default the sequence {@code ..}.
     * </p>
     * <p>
     * Warnings about rejected values are rate limited. No warning is emitted for a
     * {@code null} value.
     * </p>
     * <p>
     * Performs a single scan and, unless a warning is emitted, no allocation.
     * </p>
     *
     * @param value     the value to check, may be {@code null}
     * @param timestamp the timestamp of the logging event, used to rate limit warnings
     * @return the value unchanged if it is safe, {@code null} otherwise
     * @since 1.6.11
     */
    public String sanitizeValue(String value, long timestamp) {
        if (value == null) {
            return null;
        }
        final int len = value.length();
        if(len == 0) {
            if (!invocationGate.isTooSoon(timestamp)) {
                addWarn(String.format(EMPTY_VALUE_WARNING, getDiscriminatorName(), value, defaultValue));
            }
            return null;
        }

        if(!secondaryValidation(value, timestamp)) {
            return null;
        }

        char previous = 0;
        final String forbiddenCharacters = getForbiddenCharacters();
        for (int i = 0; i < len; i++) {
            char c = value.charAt(i);
            if (isControlCharacter(c) || isForbiddenCharacter(c, forbiddenCharacters) || (twoCharacterBan(c, previous))) {
                if (!invocationGate.isTooSoon(timestamp)) {
                    addWarn(String.format(REJECTED_VALUE_WARNING, getDiscriminatorName(), value, defaultValue));
                }
                return null;
            }
            previous = c;
        }
        return value;
    }

    /**
     * <p>Secondary validation. This method is called after the basic non-null validation has
     * been performed.</p>
     *
     * <p>Subclasses can override this method to implement additional validation logic.</p>
     *
     * @param value the value to validate
     * @param timestamp the timestamp of the logging event
     * @return true if the value is valid, false otherwise
     * @since 1.6.11
     */
    protected boolean secondaryValidation(String value, long timestamp) {
        return true;
    }

    /**
     * <p>Two-character ban check. This method is called after the basic non-null validation has
     * been performed.</p>
     *
     * <p>Subclasses can override this method to implement additional two-character validation logic.</p>
     *
     * @param current the current character being checked
     * @param previous the previous character being checked
     * @return true if the two-character sequence is banned, false otherwise
     * @since 1.6.11
     */
    protected boolean twoCharacterBan(char current, char previous) {
        return current == DOT && previous == DOT;
    }


    private static boolean isForbiddenCharacter(char c, final String forbiddenCharacters) {
        return forbiddenCharacters.indexOf(c) != -1;
    }

    /**
     * Control characters are rejected whatever {@link #getForbiddenCharacters()} returns,
     * since no file name can carry one.
     */
    private static boolean isControlCharacter(char c) {
        return c < 0x20 || c == 0x7F;
    }

}
