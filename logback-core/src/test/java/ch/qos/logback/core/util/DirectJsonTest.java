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
package ch.qos.logback.core.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

public class DirectJsonTest {

    private String asString(DirectJson directJson) {
        return new String(directJson.flush(), StandardCharsets.UTF_8);
    }

    @Test
    public void quoteInAValueIsEscaped() {
        DirectJson directJson = new DirectJson();
        directJson.openObject();
        directJson.writeStringValue("message", "he said \"hi\"");
        directJson.closeObject();

        assertEquals("{\"message\":\"he said \\\"hi\\\"\"}", asString(directJson));
    }

    @Test
    public void quoteInAValueCannotForgeAMember() {
        DirectJson directJson = new DirectJson();
        directJson.openObject();
        directJson.writeStringValue("level", "INFO");
        directJson.writeStringValue("message", "x\",\"level\":\"ERROR");
        directJson.closeObject();

        assertEquals("{\"level\":\"INFO\",\"message\":\"x\\\",\\\"level\\\":\\\"ERROR\"}", asString(directJson));
    }

    @Test
    public void quoteInAMemberNameIsEscaped() {
        DirectJson directJson = new DirectJson();
        directJson.openObject();
        directJson.writeStringValue("a\"b", "v");
        directJson.closeObject();

        assertEquals("{\"a\\\"b\":\"v\"}", asString(directJson));
    }

    @Test
    public void backslashAndControlCharactersKeepTheirEscapes() {
        DirectJson directJson = new DirectJson();
        directJson.openObject();
        directJson.writeStringValue("message", "a\\b\nc\rd\te");
        directJson.closeObject();

        assertEquals("{\"message\":\"a\\\\b\\nc\\rd\\te\"}", asString(directJson));
    }
}
