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

import ch.qos.logback.classic.spi.LoggerContextVO;
import com.esotericsoftware.kryo.kryo5.Kryo;
import com.esotericsoftware.kryo.kryo5.KryoException;
import com.esotericsoftware.kryo.kryo5.Serializer;
import com.esotericsoftware.kryo.kryo5.io.Input;
import com.esotericsoftware.kryo.kryo5.io.Output;
import com.esotericsoftware.kryo.kryo5.serializers.CollectionSerializer;
import com.esotericsoftware.kryo.kryo5.serializers.MapSerializer;
import com.esotericsoftware.kryo.kryo5.util.MapReferenceResolver;
import org.slf4j.event.KeyValuePair;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;


public class KryoBuilder {


    static public Kryo build(EncoderVersionTag encoderVersionTag) {
        return build(encoderVersionTag.serializerType(), encoderVersionTag.streamVersion());
    }

    /**
     * Build a Kryo instance for the given serializer type and stream version.
     */
    static public Kryo build(KryoEncoder.SerializerType serializerType, byte streamVersion) {
        switch (serializerType) {
            case Vanilla:
                return buildLoggerEventKryoVO_Vanilla();
            case Custom:
                return buildCustomForVersion(streamVersion);
            default:
                throw new IllegalArgumentException("Unknown serializer type: " + serializerType);
        }
    }

    static Kryo buildCustomForVersion(byte streamVersion) {
        switch (streamVersion) {
            case KryoClassicConstants.STREAM_VERSION_5:
            case KryoClassicConstants.STREAM_VERSION_6:
                // V6 changes the framing only, the payload is the same as V5
                return buildLoggerEventKryoVO_CustomV5();
            default:
                throw new IllegalArgumentException("Unsupported stream version for Custom: "
                        + (streamVersion & 0xFF));
        }
    }

    /**
     * Kryo instance for the Vanilla format, which is for internal use only; see
     * {@link KryoEncoder.SerializerType#Vanilla}.
     *
     * <p>Only the registered classes can be written. For MDC maps, these are {@link HashMap}
     * and the unmodifiable snapshot produced by logback's MDC adapter, not, for example,
     * {@link java.util.LinkedHashMap}.
     */
    static public Kryo buildLoggerEventKryoVO_Vanilla() {

        MapReferenceResolver mapReferenceResolver = new MapReferenceResolver();
        Kryo kryo = new Kryo(mapReferenceResolver);

        kryo.register(LoggingEventKryoVO.class);
        kryo.register(LoggerContextVO.class, new VanillaLoggerContextVOSerializer());
        //kryo.register(Object.class);
        kryo.register(Object[].class);
        kryo.register(HashMap.class);
        kryo.register(java.util.ArrayList.class);

        //kryo.register(org.slf4j.helpers.BasicMarker.class);
        kryo.register(java.util.concurrent.CopyOnWriteArrayList.class);
        kryo.register(ch.qos.logback.classic.spi.IThrowableProxy[].class);
        kryo.register(ch.qos.logback.classic.spi.ThrowableProxyVO.class, new VanillaThrowableProxyVOSerializer());
        kryo.register(ch.qos.logback.classic.spi.StackTraceElementProxy[].class);
        kryo.register(ch.qos.logback.classic.spi.StackTraceElementProxy.class, new StackTraceElementProxySerializer());
        kryo.register(StackTraceElement[].class);
        kryo.register(java.lang.StackTraceElement.class, new StackTraceElementSerializer());
        kryo.register(org.slf4j.helpers.BasicMarker.class, new BasicMarkerSerializer());
        kryo.register(KeyValuePair.class, new KeyValuePairSerializer());
        // Appended so existing vanilla class ids stay stable. Logback's snapshot
        // is this wrapper; FieldSerializer cannot construct it.
        kryo.register(Collections.unmodifiableMap(new HashMap<String, String>()).getClass(),
                new MapSerializer<Map<String, String>>() {
                    @Override
                    protected Map<String, String> create(Kryo kryo, Input input,
                                                         Class<? extends Map<String, String>> type, int size) {
                        return new HashMap<>(Math.max(4, (int) (size / 0.75f) + 1));
                    }
                });
        return kryo;
    }


    /**
     * Custom codec for stream version 5 ({@link LoggingEventKryoVOSerializerV5}).
     */
    static public Kryo buildLoggerEventKryoVO_CustomV5() {
        return buildCustomKryo(new LoggingEventKryoVOSerializerV5());
    }


    static Kryo buildCustomKryo(Serializer<LoggingEventKryoVO> eventSerializer) {
        Kryo kryo = new Kryo();

        kryo.setReferences(false);

        kryo.register(LoggingEventKryoVO.class, eventSerializer);
        kryo.register(Object[].class, new ReservedIdSerializer());

        kryo.register(StackTraceElement[].class, new ReservedIdSerializer());
        // used for marker lists; same format as kryo's default serializer for ArrayList
        kryo.register(ArrayList.class, new CollectionSerializer<ArrayList<?>>() {
            @Override
            protected ArrayList<?> create(Kryo kryo, Input input, Class<? extends ArrayList<?>> type, int size) {
                // in particular, a list of nulls takes the same few bytes whatever its length
                KryoDecoder.EventInput.checkCollectionLength(input, size);
                // not sized up front, see ArgumentArraySerializerV5#read
                return new ArrayList<>();
            }
        });

        kryo.register(ch.qos.logback.classic.spi.ThrowableProxyVO.class, new ReservedIdSerializer());
        kryo.register(ch.qos.logback.classic.spi.IThrowableProxy[].class, new ReservedIdSerializer());
        kryo.register(org.slf4j.helpers.BasicMarker.class, new BasicMarkerSerializer());
        kryo.register(KeyValuePair.class, new ReservedIdSerializer());
        kryo.register(java.util.concurrent.CopyOnWriteArrayList.class, new ReservedIdSerializer());
        kryo.register(ch.qos.logback.classic.spi.StackTraceElementProxy[].class, new ReservedIdSerializer());

        // used for the properties of the logger context; same format as kryo's default serializer for HashMap
        kryo.register(HashMap.class, new MapSerializer<HashMap<?, ?>>() {
            @Override
            protected HashMap<?, ?> create(Kryo kryo, Input input, Class<? extends HashMap<?, ?>> type, int size) {
                KryoDecoder.EventInput.checkCollectionLength(input, size);
                // not sized up front, see ArgumentArraySerializerV5#read
                return new HashMap<>();
            }
        });

        return kryo;
    }

    /**
     * For the classes which are registered only for the ids of those after them to remain the same.
     * Events do not contain them, or contain them written by an explicit serializer. If the class
     * id is found in a marker list or in the properties of the logger context, the stream is
     * damaged or crafted, for example to have a huge array allocated.
     */
    private static class ReservedIdSerializer extends Serializer<Object> {

        @Override
        public void write(Kryo kryo, Output output, Object object) {
            throw new KryoException("Unexpected object of " + object.getClass());
        }

        @Override
        public Object read(Kryo kryo, Input input, Class<?> type) {
            throw new KryoException("Unexpected object of " + type);
        }
    }
}
