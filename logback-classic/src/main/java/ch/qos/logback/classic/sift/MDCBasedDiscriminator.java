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
package ch.qos.logback.classic.sift;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.sift.AbstractDiscriminator;
import ch.qos.logback.core.util.OptionHelper;

import java.util.Map;

/**
 * MDCBasedDiscriminator essentially returns the value mapped to an MDC key. If
 * the said value is null, then a default value is returned.
 * <p/>
 * <p>
 * Both Key and the DefaultValue are user specified properties.
 * </p>
 * <p>
 * MDC values containing any of the characters {@code /}, {@code \}, {@code $},
 * <code>{</code>, <code>}</code>, <code>[</code>, <code>]</code>, <code>(</code>,
 * <code>)</code> , <code>|</code>, <code>?</code>, <code>*</code>, <code>+</code>,
 * <code>%</code>, <code>,</code>, <code>@</code> or the sequence {@code ..} are rejected,
 * in which case the default value is returned. This prevents path separators, relative path components,
 * variable substitutions such as <code>${file.separator}</code>, regex
 * special characters as well as the anchor character '%' or the ',' and '@' characters from
 * leaking into file names or email addresses.
 * </p>
 *
 * <p>Moreover, the maximum length of an MDC value is limited to 64 characters.</p>
 *
 * @author Ceki G&uuml;lc&uuml;
 */
public class MDCBasedDiscriminator extends AbstractDiscriminator<ILoggingEvent> {

    private static final int MAX_MDC_VALUE = 64;
    static final String REJECTED_VALUE_LENGTH_WARNING = "%s value of length %s is longer than the maximum allowed length of " + MAX_MDC_VALUE + " characters, using default value [%s] instead";

    private String key;
    public String getKey() {
        return key;
    }
    public void setKey(String key) {
        this.key = key;
    }

    @Override
    protected String getDiscriminatorName() {
        return "MDC";
    }

    @Override
    public void start() {
        int errors = 0;
        if (OptionHelper.isNullOrEmptyOrAllSpaces(key)) {
            errors++;
            addError("The \"Key\" property must be set");
        }
        if (OptionHelper.isNullOrEmptyOrAllSpaces(defaultValue)) {
            errors++;
            addError("The \"DefaultValue\" property must be set");
        }
        if (errors == 0) {
            super.start();
        }
    }

    /**
     * Return the value associated with an MDC entry designated by the Key property.
     * If that value is null, then return the value assigned to the DefaultValue
     * property.
     * <p>
     * If the MDC value contains any of the characters {@code /}, {@code \},
     * {@code $}, <code>{</code> or <code>}</code>, or the sequence {@code ..}, then
     * the value assigned to the DefaultValue property is returned.
     * </p>
     */
    public String getDiscriminatingValue(ILoggingEvent event) {
        // http://jira.qos.ch/browse/LBCLASSIC-213
        Map<String, String> mdcMap = event.getMDCPropertyMap();
        if (mdcMap == null) {
            return defaultValue;
        }
        String mdcValue = mdcMap.get(key);
        if (mdcValue == null) {
            return defaultValue;
        } else {
            String sanitized = sanitizeValue(mdcValue, event.getTimeStamp());
            return sanitized == null ? defaultValue : sanitized;
        }
    }

    @Override
    protected boolean secondaryValidation(String value, long timestamp) {
        final int len = value.length();
        if  (len > MAX_MDC_VALUE) {
            if (!invocationGate.isTooSoon(timestamp)) {
                addWarn(String.format(REJECTED_VALUE_LENGTH_WARNING, getDiscriminatorName(), len, defaultValue));
            }
            return false;
        }
        return true;
    }


}
