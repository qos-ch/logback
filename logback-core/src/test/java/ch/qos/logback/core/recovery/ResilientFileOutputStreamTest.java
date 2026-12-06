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
package ch.qos.logback.core.recovery;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.File;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;

import ch.qos.logback.core.testUtil.CoreTestConstants;
import ch.qos.logback.core.testUtil.RandomUtil;

public class ResilientFileOutputStreamTest {

    @Test
    public void invalidBufferSizeLeavesExistingFileIntact() throws Exception {
        new File(CoreTestConstants.OUTPUT_DIR_PREFIX).mkdirs();
        File file = new File(CoreTestConstants.OUTPUT_DIR_PREFIX + "rfos" + RandomUtil.getPositiveInt() + ".log");
        byte[] content = "abc".getBytes();
        Files.write(file.toPath(), content);

        assertThrows(IllegalArgumentException.class, () -> new ResilientFileOutputStream(file, false, 0));

        assertArrayEquals(content, Files.readAllBytes(file.toPath()));
    }
}
