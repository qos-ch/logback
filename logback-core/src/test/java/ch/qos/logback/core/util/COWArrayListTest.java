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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

public class COWArrayListTest {

    Integer[] model = new Integer[0];
    COWArrayList<Integer> cowaList = new COWArrayList<Integer>(model);

    @BeforeEach
    public void setUp() throws Exception {
    }

    @AfterEach
    public void tearDown() throws Exception {
    }

    @Test
    public void basicToArray() {
        cowaList.add(1);
        Object[] result = cowaList.toArray();
        assertArrayEquals(new Integer[] { 1 }, result);
    }

    @Test
    public void basicToArrayWithModel() {
        cowaList.add(1);
        Integer[] result = cowaList.toArray(model);
        assertArrayEquals(new Integer[] { 1 }, result);
    }

    @Test
    public void basicToArrayTyped() {
        cowaList.add(1);
        Integer[] result = cowaList.asTypedArray();
        assertArrayEquals(new Integer[] { 1 }, result);
    }

    /**
     * A reader which refreshes the copy while the list is being modified must not leave that
     * copy marked as fresh. CopyOnWriteArrayList calls contains() on the argument of removeAll()
     * before it installs the new array, which stands in for such a reader.
     */
    @Test
    public void removeAllShouldNotLeaveAStaleCopy() {
        cowaList.add(1);
        cowaList.add(2);
        cowaList.asTypedArray();

        Collection<Integer> toRemove = new ArrayList<Integer>(Arrays.asList(1, 2)) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean contains(Object o) {
                cowaList.asTypedArray();
                return super.contains(o);
            }
        };

        cowaList.removeAll(toRemove);
        assertArrayEquals(new Integer[] {}, cowaList.asTypedArray());
    }

    /**
     * Same reader, this time during addAll(): CopyOnWriteArrayList calls toArray() on its
     * argument before it installs the new array.
     */
    @Test
    public void addAllShouldNotLeaveAStaleCopy() {
        cowaList.add(1);
        cowaList.asTypedArray();

        Collection<Integer> toAdd = new ArrayList<Integer>(Arrays.asList(2)) {
            private static final long serialVersionUID = 1L;

            @Override
            public Object[] toArray() {
                cowaList.asTypedArray();
                return super.toArray();
            }
        };

        cowaList.addAll(toAdd);
        assertArrayEquals(new Integer[] { 1, 2 }, cowaList.asTypedArray());
    }

}
