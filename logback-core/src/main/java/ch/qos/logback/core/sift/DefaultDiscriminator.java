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

/**
 * @author Ceki G&uuml;lc&uuml;
 */
public class DefaultDiscriminator<E> extends AbstractDiscriminator<E> {

    static public final String DEFAULT = "default";

    @Override
    protected String getDiscriminatorName() {
        return "DefaultDiscriminator";
    }

    public String getDiscriminatingValue(E e) {
        return DEFAULT;
    }

    public String getKey() {
        return DEFAULT;
    }

    @Override
    protected String getForbiddenCharacters() {
        return "";
    }
}
