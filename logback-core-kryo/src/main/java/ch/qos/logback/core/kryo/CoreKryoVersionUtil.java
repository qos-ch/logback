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

package ch.qos.logback.core.kryo;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Utility class for retrieving version information of the "logback-core-kryo" module.
 *
 * <p>Retrieving version information by self-declared properties solves the issue of collapsed
 * MANIFEST.MF files as encountered in fat-jars. This code must be located in the encompassing
 * module, as resources of a named module are encapsulated, and cannot be shared.
 * </p>
 *
 * @since 1.7.0
 */
public class CoreKryoVersionUtil {

    static final String CORE_KRYO_MODULE_NAME = "logback-core-kryo";
    static final String CORE_KRYO_MODULE_VERSION_PROPERTIES_FILE = CORE_KRYO_MODULE_NAME + "-version.properties";
    static final String CORE_KRYO_MODULE_VERSION_PROPERTY_KEY = CORE_KRYO_MODULE_NAME + "-version";

    /**
     * Retrieves the version of the "logback-core-kryo" module from the
     * "logback-core-kryo-version.properties" file located in the package of
     * {@link KryoCoreConstants}.
     *
     * @return the version of the "logback-core-kryo" module, or null if it cannot be determined
     */
    static public String getVersionBySelfDeclaredProperties() {
        Properties props = new Properties();

        try (InputStream is = KryoCoreConstants.class.getResourceAsStream(CORE_KRYO_MODULE_VERSION_PROPERTIES_FILE)) {
            if (is != null) {
                props.load(is);
                return props.getProperty(CORE_KRYO_MODULE_VERSION_PROPERTY_KEY);
            } else {
                return null;
            }
        } catch (IOException e) {
            return null;
        }
    }
}
