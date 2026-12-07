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


package ch.qos.logback.core.rolling.helper;

import ch.qos.logback.core.ContextBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.zip.GZIPOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class GZCompressionStrategyTest {

    @TempDir
    File tempDir;

    @Test
    public void destinationFileIsClosedWhenGZIPHeaderWriteFails() throws IOException {
        File original = new File(tempDir, "test.log");
        Files.write(original.toPath(), "hello".getBytes());
        File compressed = new File(tempDir, "test.log.gz");

        final OutputStream[] destination = new OutputStream[1];
        GZCompressionStrategy strategy = new GZCompressionStrategy() {
            @Override
            GZIPOutputStream newGZIPOutputStream(OutputStream out) throws IOException {
                destination[0] = out;
                throw new IOException("simulated GZIP header write failure");
            }
        };
        strategy.setContext(new ContextBase());

        strategy.compress(original.getPath(), compressed.getPath(), "test.log");

        assertNotNull(destination[0]);
        assertFalse(((FileOutputStream) destination[0]).getFD().valid(), "destination file stream must be closed");
        assertTrue(original.exists(), "original file must be left intact");
    }
}
