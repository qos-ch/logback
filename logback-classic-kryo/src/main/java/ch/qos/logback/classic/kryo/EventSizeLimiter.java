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

import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.classic.spi.ThrowableProxyVO;
import org.slf4j.Marker;
import org.slf4j.event.KeyValuePair;
import org.slf4j.helpers.BasicMarkerFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Caps each field of an event before it is encoded, so that unreasonably large values, whether
 * logged by accident or with malicious intent, do not exhaust memory: the encoder's id caches
 * retain many of the strings they are given.
 *
 * <p>Sizes are numbers of Java {@code char}s before encoding and compression. Strings keep their
 * beginning, and end with a marker telling their original length, which counts towards the cap.
 * Collections keep their first elements.
 *
 * <p>Where a limit applies to the values of a collection as a whole, the largest ones are cut and
 * the smaller ones are kept whole, whatever their order. Otherwise, a user inadvertently logging
 * a large value, say a request body, would lose the values next to it.
 *
 * <p>{@link KryoDecoder} uses this class as well, to drop the version 6 events which exceed a limit.
 * Hence, if a limit is raised, decoders already released drop the events beyond their own limit.
 *
 * <p>There is no limit on the total size of an event, which may thus still not fit in the
 * encoder's buffer.
 *
 * <p>The fields of the {@link LoggingEventKryoVO} are replaced, but the arrays, collections and
 * objects they refer to may be shared with other appenders and are never modified. Not
 * thread-safe.
 *
 * @since 1.6.9
 */
class EventSizeLimiter {

    static final int MAX_MESSAGE = 32 * 1024;
    static final int MAX_THREAD_NAME = 512;
    static final int MAX_LOGGER_NAME = 512;

    static final int MAX_ARGUMENTS = 32;
    static final int MAX_ARGUMENTS_TOTAL = 32 * 1024;

    static final int MAX_KEY_VALUE_PAIRS = 32;
    static final int MAX_KVP_KEY = 256;
    /** Values only. */
    static final int MAX_KVP_VALUES_TOTAL = 32 * 1024;

    static final int MAX_MDC_ENTRIES = 32;
    static final int MAX_MDC_KEY = 256;
    /** Values only. */
    static final int MAX_MDC_VALUES_TOTAL = 4 * 1024;

    static final int MAX_MARKERS = 32;
    static final int MAX_MARKER_NAME = 256;

    static final int MAX_CALLER_DATA = 32;

    static final int MAX_THROWABLE_MESSAGE = 4 * 1024;
    static final int MAX_THROWABLE_CLASS_NAME = 1024;
    /** Per throwable. The same as the JVM's default maximum. */
    static final int MAX_STACK_FRAMES = 1024;
    /** Per throwable. */
    static final int MAX_SUPPRESSED = 2;
    /** The event's throwable is at depth 1, its cause and suppressed exceptions at depth 2. */
    static final int MAX_THROWABLE_DEPTH = 6;
    /**
     * Per event: the limits on depth and on suppressed exceptions still allow hundreds. It exceeds
     * {@link #MAX_THROWABLE_DEPTH} so that a long chain of causes leaves room for some suppressed
     * exceptions.
     */
    static final int MAX_THROWABLES = 8;

    private static final int MAX_OMITTED_KEYS_REPORTED = 5;

    private final Consumer<String> warner;
    /** Fields already warned about: one warning each, lest the warnings become a flood. */
    private final Set<String> warned = new HashSet<>();
    private String loggerName;

    EventSizeLimiter(Consumer<String> warner) {
        this.warner = warner;
    }

    void limit(LoggingEventKryoVO event) {
        event.loggerName = cap(event.loggerName, MAX_LOGGER_NAME, "logger name");
        loggerName = event.loggerName;
        event.threadName = cap(event.threadName, MAX_THREAD_NAME, "thread name");
        event.message = cap(event.message, MAX_MESSAGE, "message");
        event.argumentArray = limitArguments(event.argumentArray);
        event.keyValuePairList = limitKeyValuePairs(event.keyValuePairList);
        event.mdcPropertyMap = limitMDC(event.mdcPropertyMap);
        event.markerList = limitMarkers(event.markerList);
        if (event.callerData != null && event.callerData.length > MAX_CALLER_DATA) {
            warnCount("caller data", event.callerData.length, MAX_CALLER_DATA);
            event.callerData = Arrays.copyOf(event.callerData, MAX_CALLER_DATA);
        }
        if (event.throwableProxyVO != null) {
            event.throwableProxyVO = limitThrowable(event.throwableProxyVO, 1, new int[1]);
        }
    }

    private Object[] limitArguments(Object[] arguments) {
        if (arguments == null) {
            return null;
        }
        Object[] result = arguments;
        if (arguments.length > MAX_ARGUMENTS) {
            warnCount("arguments", arguments.length, MAX_ARGUMENTS);
            result = Arrays.copyOf(arguments, MAX_ARGUMENTS, Object[].class);
        }
        int cut = maxLengthPerString(result, MAX_ARGUMENTS_TOTAL, "arguments");
        if (cut == Integer.MAX_VALUE) {
            return result;
        }
        Object[] copy = new Object[result.length];
        for (int i = 0; i < copy.length; i++) {
            copy[i] = truncateObject(result[i], cut);
        }
        return copy;
    }

    private List<KeyValuePair> limitKeyValuePairs(List<KeyValuePair> pairs) {
        if (pairs == null) {
            return null;
        }
        int size = pairs.size();
        if (size > MAX_KEY_VALUE_PAIRS) {
            warnCount("key-value pairs", size, MAX_KEY_VALUE_PAIRS);
            size = MAX_KEY_VALUE_PAIRS;
        }
        boolean changed = size < pairs.size();
        Object[] values = new Object[size];
        for (int i = 0; i < size; i++) {
            KeyValuePair pair = pairs.get(i);
            if (pair == null) {
                continue;
            }
            // the encoder would do this conversion later, too late to measure the result
            values[i] = LoggingEventKryoVO.safeObject(pair.value);
            changed |= values[i] != pair.value || isLonger(pair.key, MAX_KVP_KEY);
        }
        int cut = maxLengthPerString(values, MAX_KVP_VALUES_TOTAL, "key-value pair values");
        if (!changed && cut == Integer.MAX_VALUE) {
            return pairs;
        }
        List<KeyValuePair> copy = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            KeyValuePair pair = pairs.get(i);
            copy.add(pair == null ? null : new KeyValuePair(cap(pair.key, MAX_KVP_KEY, "key-value pair key"),
                    truncateObject(values[i], cut)));
        }
        return copy;
    }

    /** Returns the same instance unless a limit is exceeded: the encoder caches maps by identity. */
    private Map<String, String> limitMDC(Map<String, String> mdc) {
        if (mdc == null) {
            return null;
        }
        boolean changed = mdc.size() > MAX_MDC_ENTRIES;
        for (String key : mdc.keySet()) {
            changed |= isLonger(key, MAX_MDC_KEY);
        }
        Map<String, String> kept = mdc;
        if (changed) {
            kept = new HashMap<>();
            List<String> omitted = new ArrayList<>();
            int count = 0;
            for (Map.Entry<String, String> entry : mdc.entrySet()) {
                if (count < MAX_MDC_ENTRIES) {
                    kept.put(cap(entry.getKey(), MAX_MDC_KEY, "MDC key"), entry.getValue());
                    count++;
                } else if (omitted.size() < MAX_OMITTED_KEYS_REPORTED) {
                    omitted.add(truncate(entry.getKey(), MAX_MDC_KEY));
                } else {
                    break;
                }
            }
            if (!omitted.isEmpty()) {
                warn("MDC entries", mdc.size() + " elements, only " + MAX_MDC_ENTRIES
                        + " are kept. Omitted keys include " + omitted);
            }
        }
        int cut = maxLengthPerString(kept.values().toArray(), MAX_MDC_VALUES_TOTAL, "MDC values");
        if (cut == Integer.MAX_VALUE) {
            return kept;
        }
        Map<String, String> copy = new HashMap<>();
        for (Map.Entry<String, String> entry : kept.entrySet()) {
            copy.put(entry.getKey(), truncate(entry.getValue(), cut));
        }
        return copy;
    }

    /** Only the name of a marker is encoded, not the markers it refers to. */
    private List<Marker> limitMarkers(List<Marker> markers) {
        if (markers == null) {
            return null;
        }
        int size = markers.size();
        if (size > MAX_MARKERS) {
            warnCount("markers", size, MAX_MARKERS);
            size = MAX_MARKERS;
        }
        boolean changed = size < markers.size();
        for (int i = 0; i < size; i++) {
            Marker marker = markers.get(i);
            changed |= marker != null && isLonger(marker.getName(), MAX_MARKER_NAME);
        }
        if (!changed) {
            return markers;
        }
        List<Marker> copy = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            Marker marker = markers.get(i);
            if (marker != null && isLonger(marker.getName(), MAX_MARKER_NAME)) {
                String name = cap(marker.getName(), MAX_MARKER_NAME, "marker name");
                // detached: a factory would retain each marker
                marker = new BasicMarkerFactory().getDetachedMarker(name);
            }
            copy.add(marker);
        }
        return copy;
    }

    /**
     * Causes are visited before suppressed exceptions, so that the chain of causes of the event's
     * throwable has precedence under {@link #MAX_THROWABLES}.
     *
     * @param count number of throwables kept so far in this event
     */
    private ThrowableProxyVO limitThrowable(ThrowableProxyVO throwable, int depth, int[] count) {
        count[0]++;
        String className = cap(throwable.getClassName(), MAX_THROWABLE_CLASS_NAME, "throwable class name");
        String message = cap(throwable.getMessage(), MAX_THROWABLE_MESSAGE, "throwable message");
        String overridingMessage = cap(throwable.getOverridingMessage(), MAX_THROWABLE_MESSAGE,
                "throwable overriding message");

        StackTraceElementProxy[] frames = throwable.getStackTraceElementProxyArray();
        int commonFrames = throwable.getCommonFrames();
        if (frames != null && frames.length > MAX_STACK_FRAMES) {
            warnCount("stack frames", frames.length, MAX_STACK_FRAMES);
            // Common frames are the last ones, hence cut first. At least 1 must remain, as
            // "Caused by:" is printed only if there are common frames.
            if (commonFrames > 0) {
                commonFrames = Math.max(1, commonFrames - (frames.length - MAX_STACK_FRAMES));
            }
            frames = Arrays.copyOf(frames, MAX_STACK_FRAMES);
        }

        IThrowableProxy cause = limitCause(throwable.getCause(), depth, count);
        IThrowableProxy[] suppressed = limitSuppressed(throwable.getSuppressed(), depth, count);

        if (className == throwable.getClassName() && message == throwable.getMessage()
                && overridingMessage == throwable.getOverridingMessage()
                && frames == throwable.getStackTraceElementProxyArray() && cause == throwable.getCause()
                && suppressed == throwable.getSuppressed()) {
            return throwable;
        }
        return ThrowableProxyVO.builder()
                .setClassName(className)
                .setMessage(message)
                .setOverridingMessage(overridingMessage)
                .setCommonFramesCount(commonFrames)
                .setStackTraceElementProxyArray(frames)
                .setCause(cause)
                .setSuppressed(suppressed)
                .setCyclic(throwable.isCyclic())
                .build();
    }

    private IThrowableProxy limitCause(IThrowableProxy cause, int depth, int[] count) {
        if (cause == null) {
            return null;
        }
        if (!hasRoom(depth, count)) {
            return null;
        }
        if (depth + 1 == MAX_THROWABLE_DEPTH && cause.getCause() != null) {
            // the last cause that can be kept: the root cause is the most useful one
            warn("causes", "nested more than " + MAX_THROWABLE_DEPTH
                    + " deep, the causes before the root cause are omitted");
            while (cause.getCause() != null) {
                cause = cause.getCause();
            }
        }
        return limitThrowable(asVO(cause), depth + 1, count);
    }

    private IThrowableProxy[] limitSuppressed(IThrowableProxy[] suppressed, int depth, int[] count) {
        if (suppressed == null || suppressed.length == 0) {
            return suppressed;
        }
        if (suppressed.length > MAX_SUPPRESSED) {
            warnCount("suppressed exceptions", suppressed.length, MAX_SUPPRESSED);
        }
        List<IThrowableProxy> kept = new ArrayList<>(MAX_SUPPRESSED);
        boolean changed = suppressed.length > MAX_SUPPRESSED;
        for (int i = 0; i < suppressed.length && i < MAX_SUPPRESSED; i++) {
            if (!hasRoom(depth, count)) {
                changed = true;
                break;
            }
            IThrowableProxy limited = limitThrowable(asVO(suppressed[i]), depth + 1, count);
            changed |= limited != suppressed[i];
            kept.add(limited);
        }
        return changed ? kept.toArray(new IThrowableProxy[0]) : suppressed;
    }

    /** Whether a throwable nested in one at {@code depth} may be kept. */
    private boolean hasRoom(int depth, int[] count) {
        if (depth >= MAX_THROWABLE_DEPTH) {
            warn("nested throwables", "nested more than " + MAX_THROWABLE_DEPTH + " deep, the deeper ones are omitted");
            return false;
        }
        if (count[0] >= MAX_THROWABLES) {
            warn("throwables", "more than " + MAX_THROWABLES + " in one event, the others are omitted");
            return false;
        }
        return true;
    }

    private static ThrowableProxyVO asVO(IThrowableProxy throwable) {
        return (throwable instanceof ThrowableProxyVO) ? (ThrowableProxyVO) throwable
                : ThrowableProxyVO.build(throwable);
    }

    /**
     * Returns the maximum length to apply to each of the strings among {@code values}, so that
     * their total length does not exceed {@code max}. Strings longer than the returned length are
     * to be truncated to it, the others are to be left as is. Returns {@link Integer#MAX_VALUE}
     * if the total is already within {@code max}.
     */
    private int maxLengthPerString(Object[] values, int max, String field) {
        long total = 0;
        int strings = 0;
        for (Object value : values) {
            if (value instanceof String) {
                total += ((String) value).length();
                strings++;
            }
        }
        if (total <= max) {
            return Integer.MAX_VALUE;
        }
        warn(field, total + " chars in total, the largest are truncated to keep " + max);
        int[] lengths = new int[strings];
        int n = 0;
        for (Object value : values) {
            if (value instanceof String) {
                lengths[n++] = ((String) value).length();
            }
        }
        // From the shortest on, keep whole each string within an equal share of what remains.
        // The first one beyond it, and thus all the longer ones, are cut to that share.
        Arrays.sort(lengths);
        int remaining = max;
        for (int i = 0; i < n; i++) {
            int share = remaining / (n - i);
            if (lengths[i] > share) {
                return share;
            }
            remaining -= lengths[i];
        }
        throw new IllegalStateException("unreachable, as total > max");
    }

    private String cap(String s, int max, String field) {
        if (!isLonger(s, max)) {
            return s;
        }
        warn(field, s.length() + " chars, truncated to " + max);
        return truncate(s, max);
    }

    private static boolean isLonger(String s, int max) {
        return s != null && s.length() > max;
    }

    private static Object truncateObject(Object value, int max) {
        return (value instanceof String) ? truncate((String) value, max) : value;
    }

    /** Cuts {@code s} to at most {@code max} chars, the marker included. */
    static String truncate(String s, int max) {
        if (!isLonger(s, max)) {
            return s;
        }
        String marker = "...[truncated: " + s.length() + " chars]";
        int kept = Math.max(0, max - marker.length());
        if (kept > 0 && Character.isHighSurrogate(s.charAt(kept - 1))) {
            kept--;
        }
        return s.substring(0, kept) + marker;
    }

    private void warnCount(String field, int count, int max) {
        warn(field, count + " elements, only the first " + max + " are kept");
    }

    private void warn(String field, String problem) {
        if (warned.add(field)) {
            warner.accept("Event of logger [" + loggerName + "] exceeds a size limit, " + field + ": " + problem
                    + ".");
        }
    }
}
