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

import ch.qos.logback.classic.util.ClassicVersionUtil;
import ch.qos.logback.core.Context;
import ch.qos.logback.core.kryo.CoreKryoVersionUtil;
import ch.qos.logback.core.status.WarnStatus;
import ch.qos.logback.core.util.VersionUtil;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Utility class for retrieving version information of the "logback-classic-kryo" module
 * and for checking it against the versions of the modules it depends on.
 *
 * <p>Retrieving version information by self-declared properties solves the issue of collapsed
 * MANIFEST.MF files as encountered in fat-jars. This code must be located in the encompassing
 * module, as resources of a named module are encapsulated, and cannot be shared.
 * </p>
 *
 * @since 1.7.0
 */
public class ClassicKryoVersionUtil {

    static final String CLASSIC_KRYO_MODULE_NAME = "logback-classic-kryo";
    static final String CLASSIC_KRYO_MODULE_VERSION_PROPERTIES_FILE = CLASSIC_KRYO_MODULE_NAME + "-version.properties";
    static final String CLASSIC_KRYO_MODULE_VERSION_PROPERTY_KEY = CLASSIC_KRYO_MODULE_NAME + "-version";

    static final String CORE_KRYO_MODULE_NAME = "logback-core-kryo";
    static final String CLASSIC_MODULE_NAME = "logback-classic";

    /**
     * Retrieves the version of the "logback-classic-kryo" module from the
     * "logback-classic-kryo-version.properties" file located in the package of
     * {@link KryoClassicConstants}.
     *
     * @return the version of the "logback-classic-kryo" module, or null if it cannot be determined
     */
    static public String getVersionBySelfDeclaredProperties() {
        Properties props = new Properties();

        try (InputStream is = KryoClassicConstants.class.getResourceAsStream(CLASSIC_KRYO_MODULE_VERSION_PROPERTIES_FILE)) {
            if (is != null) {
                props.load(is);
                return props.getProperty(CLASSIC_KRYO_MODULE_VERSION_PROPERTY_KEY);
            } else {
                return null;
            }
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Checks that the versions of logback-core-kryo and logback-classic are the same as the
     * version of logback-classic-kryo. Findings are reported as status messages in the context.
     *
     * <p>logback-core is not checked here, as logback-classic already checks it against itself
     * during initialization.
     * </p>
     *
     * @param context the context where status messages are reported
     */
    static public void checkVersions(Context context) {
        try {
            String classicKryoVersion = getVersionBySelfDeclaredProperties();
            String coreKryoVersion = CoreKryoVersionUtil.getVersionBySelfDeclaredProperties();
            String classicVersion = ClassicVersionUtil.getVersionBySelfDeclaredProperties();

            VersionUtil.addFoundVersionStatus(context, CLASSIC_KRYO_MODULE_NAME, classicKryoVersion);
            checkDependencyVersion(context, classicKryoVersion, coreKryoVersion, CORE_KRYO_MODULE_NAME);
            checkDependencyVersion(context, classicKryoVersion, classicVersion, CLASSIC_MODULE_NAME);
        } catch (LinkageError e) {
            // e.g. logback-core or logback-classic too old to offer the version utility methods
            addWarn(context, e.toString());
            addWarn(context, "Could not check the versions of modules required by " + CLASSIC_KRYO_MODULE_NAME + ".");
        }
    }

    private static void checkDependencyVersion(Context context, String dependerVersion, String dependencyVersion, String dependencyName) {
        if (dependerVersion == null || !dependerVersion.equals(dependencyVersion)) {
            VersionUtil.addFoundVersionStatus(context, dependencyName, dependencyVersion);
            addWarn(context, String.format("Versions of %s and %s are different or unknown.", CLASSIC_KRYO_MODULE_NAME, dependencyName));
        }
    }

    private static void addWarn(Context context, String msg) {
        context.getStatusManager().add(new WarnStatus(msg, context));
    }
}
