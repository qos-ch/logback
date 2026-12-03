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

package ch.qos.logback.classic.kryo;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.status.Status;
import ch.qos.logback.core.status.testUtil.StatusChecker;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class ClassicKryoVersionUtilTest {
    // Beware: ----------------------------------------
    // Beware:  needs to be updated upon version change
    // Beware: ----------------------------------------
    static final String EXPECTED_VERSION = "1.7";

    LoggerContext loggerContext = new LoggerContext();
    StatusChecker statusChecker = new StatusChecker(loggerContext);

    @Test
    public void bySelfDeclaredProperties() {
        String version = ClassicKryoVersionUtil.getVersionBySelfDeclaredProperties();
        assertNotNull(version);
        assertTrue(version.startsWith(EXPECTED_VERSION), version);
    }

    @Test
    public void matchingVersionsYieldNoWarning() {
        ClassicKryoVersionUtil.checkVersions(loggerContext);
        String version = ClassicKryoVersionUtil.getVersionBySelfDeclaredProperties();
        statusChecker.assertContainsMatch(Status.INFO, "Found logback-classic-kryo version " + version);
        assertEquals(Status.INFO, statusChecker.getHighestLevel(0));
    }

    @Test
    public void encoderStartChecksVersions() {
        KryoEncoder encoder = new KryoEncoder();
        encoder.setContext(loggerContext);
        encoder.start();
        statusChecker.assertContainsMatch(Status.INFO, "Found logback-classic-kryo version");
    }
}
