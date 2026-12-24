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
package ch.qos.logback.core.model.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import ch.qos.logback.core.ContextBase;

public class VariableSubstitutionsHelperTest {

    private static final String SECRET_VALUE = "s3cr3t-value";

    private final Locale initialLocale = Locale.getDefault();
    private final VariableSubstitutionsHelper helper = new VariableSubstitutionsHelper(new ContextBase());

    @AfterEach
    public void tearDown() {
        Locale.setDefault(initialLocale);
    }

    @Test
    public void confidentialReferencesAreBlurred() {
        Locale.setDefault(Locale.ROOT);
        assertEquals(VariableSubstitutionsHelper.BLURRED_STR,
                helper.sanitizeIfConfidential("${DB_PASSWORD}", SECRET_VALUE));
        assertEquals(VariableSubstitutionsHelper.BLURRED_STR,
                helper.sanitizeIfConfidential("${API_SECRET}", SECRET_VALUE));
        assertEquals(VariableSubstitutionsHelper.BLURRED_STR,
                helper.sanitizeIfConfidential("${CONFIDENTIAL_TOKEN}", SECRET_VALUE));
        assertEquals(SECRET_VALUE, helper.sanitizeIfConfidential("${LOG_DIR}", SECRET_VALUE));
    }

    @Test
    public void confidentialReferencesAreBlurredRegardlessOfDefaultLocale() {
        // in the Turkish and Azeri locales 'I' lowercases to the dotless 'ı' (U+0131)
        for (Locale locale : new Locale[] { new Locale("tr", "TR"), new Locale("az", "AZ") }) {
            Locale.setDefault(locale);
            assertEquals(VariableSubstitutionsHelper.BLURRED_STR,
                    helper.sanitizeIfConfidential("${CONFIDENTIAL_TOKEN}", SECRET_VALUE), locale.toString());
            assertEquals(VariableSubstitutionsHelper.BLURRED_STR,
                    helper.sanitizeIfConfidential("${ConfIdential}", SECRET_VALUE), locale.toString());
        }
    }
}
