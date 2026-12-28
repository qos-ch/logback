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

import ch.qos.logback.core.status.ErrorStatus;
import ch.qos.logback.core.status.WarnStatus;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.zip.GZIPOutputStream;

import static ch.qos.logback.core.rolling.helper.CompressionMode.GZ_SUFFIX;

public class GZCompressionStrategy extends CompressionStrategyBase {


    @Override
    public void compress(String originalFileName, String compressedFileName, String innerEntryName) {

        File file2gz = new File(originalFileName);

        if (!file2gz.exists()) {
            addStatus(new WarnStatus("The file to compress named [" + originalFileName + "] does not exist.", this));

            return;
        }

        if (!compressedFileName.endsWith(GZ_SUFFIX)) {
            compressedFileName = compressedFileName + GZ_SUFFIX;
        }

        File gzedFile = new File(compressedFileName);

        if (gzedFile.exists()) {
            addWarn("The target compressed file named [" + compressedFileName + "] exist already. Aborting file compression.");
            return;
        }

        addInfo("GZ compressing [" + file2gz + "] as [" + gzedFile + "]");
        createMissingTargetDirsIfNecessary(gzedFile);
        boolean compressionSucceeded = false;
        try (FileInputStream fis = new FileInputStream(originalFileName);
             FileOutputStream fos = new FileOutputStream(compressedFileName);
             GZIPOutputStream gzos = newGZIPOutputStream(fos)) {

            byte[] inbuf = new byte[BUFFER_SIZE];
            int n;

            while ((n = fis.read(inbuf)) != -1) {
                gzos.write(inbuf, 0, n);
            }

            compressionSucceeded = true;
            addInfo("Done GZ compressing [" + file2gz + "] as [" + gzedFile + "]");
        } catch (Exception e) {
            addStatus(new ErrorStatus("Error occurred while compressing [" + originalFileName + "] into [" + compressedFileName + "].", this, e));
        }


        // Delete the original only after successful compression so a failure leaves it intact.
        if (compressionSucceeded) {
            if (!file2gz.delete()) {
                addStatus(new WarnStatus("Could not delete [" + originalFileName + "].", this));
            }
        } else {
            addStatus(new WarnStatus("Compression of [" + originalFileName + "] failed. Original file left intact.", this));
        }

    }

    GZIPOutputStream newGZIPOutputStream(OutputStream out) throws IOException {
        return new GZIPOutputStream(out, BUFFER_SIZE);
    }

}
