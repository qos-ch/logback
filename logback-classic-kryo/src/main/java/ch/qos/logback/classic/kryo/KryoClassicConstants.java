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

public class KryoClassicConstants {


    public static final int DEFAULT_MAX_EVENTS_BEFORE_RESET = 8*1024;

    /**
     * Most bytes to which a decoder expands a compressed string, i.e. 96 KiB; an event with a
     * longer one is treated as damaged. This is the UTF-8 size of the longest string that
     * {@link EventSizeLimiter} lets through, at the maximum of 3 bytes per char.
     *
     * <p>Raising {@link EventSizeLimiter#MAX_MESSAGE} raises this limit as well, but decoders
     * already released will reject the strings beyond their own limit.
     */
    static final int MAX_DECOMPRESSED_STRING_SIZE = ReusableUtf8.MAX_BYTES_PER_CHAR * EventSizeLimiter.MAX_MESSAGE;

    /**
     * Most throwables nested in one another that a decoder reads, lest a crafted event overflow
     * the stack. Far more than any plausible chain of causes: encoders before 1.6.9 had no limit.
     * For version 6 streams, {@link EventSizeLimiter#MAX_THROWABLE_DEPTH} applies as well.
     */
    static final int MAX_NESTED_THROWABLES = 64;

    /** Magic identifying a Kryo event stream. */
    public static final byte[] STREAM_MAGIC = { 'S', 'T', 'W', 'D' };

    /**
     * Version 0: Vanilla, i.e. Kryo's default serializers. Event payloads are not framed.
     * For internal use only; see {@link KryoEncoder.SerializerType#Vanilla}.
     */
    public static final byte STREAM_VERSION_0 = 0;

    /**
     * Version 5: Custom uses {@link LoggingEventKryoVOSerializerV5} (presence bitmap,
     * packed epoch-second/nanos delta, shared long-string serializer). Event payloads
     * are framed ({@link StreamFrameV5}).
     */
    public static final byte STREAM_VERSION_5 = 5;

    /**
     * Version 6: the same serializers as version 5, framed with {@link StreamFrameV6}: a
     * 15-bit CRC over the whole payload, seeded from an 8-byte header.
     */
    public static final byte STREAM_VERSION_6 = 6;


    /**
     * Size of the fixed stream header: magic (4) + version (1) + flags (1). Version 6 headers
     * carry two more bytes, see {@link #streamHeaderSize(byte)}.
     */
    public static final int STREAM_HEADER_SIZE = 6;

    /** Size of the stream header of the given version. */
    public static int streamHeaderSize(byte streamVersion) {
        return streamVersion == STREAM_VERSION_6 ? StreamFrameV6.HEADER_SIZE : STREAM_HEADER_SIZE;
    }

    /** True when the body after the stream header uses framed EVENT/CLOSE records. */
    public static boolean isFramed(byte streamVersion) {
        return streamVersion == STREAM_VERSION_5 || streamVersion == STREAM_VERSION_6;
    }

    /** Flag bit: Custom serializers (unset means Vanilla). */
    public static final byte FLAG_CUSTOM_SERIALIZER = 0x01;

}
