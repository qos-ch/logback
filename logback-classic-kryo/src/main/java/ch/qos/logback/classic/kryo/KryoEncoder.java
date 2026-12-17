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

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.encoder.EncoderBase;
import com.esotericsoftware.kryo.kryo5.Kryo;
import com.esotericsoftware.kryo.kryo5.io.Output;

import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;

import static ch.qos.logback.classic.kryo.KryoClassicConstants.*;

public class KryoEncoder extends EncoderBase<ILoggingEvent> {


    /**
     * Serializer families. {@link #Custom} is the supported format.
     */
    public enum SerializerType {
        /**
         * Kryo's default serializers, stream version 0, unframed. For internal use only, for
         * example as a baseline in tests and size comparisons. This format is not advertised or
         * documented for users, offers no resynchronisation after damage and no decoding from
         * an epoch, and may change or be removed without notice. {@link KryoDecoder} refuses it
         * unless {@link KryoDecoder#setTrustedSource(boolean)} is enabled.
         */
        Vanilla,
        /** Logback's own serializers, stream version 6, framed. The supported format. */
        Custom
    };

    static int MAX_BUFFER_SIZE = 1024 * 64;
    private static final byte[] NO_BYTES = new byte[0];

    static final String STREAM_VERSION_5_WARNING = "Stream version " + STREAM_VERSION_5
            + " is deprecated and no longer written: its frames are poorly protected against damage, and"
            + " decoders from logback 1.6.7 and 1.6.8 can be made to drop events by a logged string"
            + " containing \"STWD\"."
            + " Using stream version " + STREAM_VERSION_6 + " instead. Decoders that predate stream version "
            + STREAM_VERSION_6 + " cannot read the resulting files.";

    Kryo kryo;
    byte[] buffer = new byte[MAX_BUFFER_SIZE];
    Output output = new Output(buffer);

    SerializerType serializerType = SerializerType.Custom;
    byte streamVersion = STREAM_VERSION_6;
    /** True once {@link #setStreamVersion(int)} was called, e.g. from configuration. */
    boolean streamVersionExplicitlySet = false;

    int eventsInEpoch;
    /**
     * True if an event could not be encoded: the epoch must end before the next event, see
     * {@link #abandonEpoch()}.
     */
    boolean epochAbandoned = false;
    int maxEventsBeforeReset = DEFAULT_MAX_EVENTS_BEFORE_RESET;

    /** Source of the per-header CRC seed of version 6 streams; replaceable in tests. */
    IntSupplier crcSeedSource = () -> ThreadLocalRandom.current().nextInt();
    /** CRC seed of the current version 6 epoch, set by {@link #headerBytes()}. */
    int crcSeed;

    /**
     * Tests only: lets {@link #start()} keep stream version 5 instead of replacing it by 6.
     * Version 5 files must still be decodable, and tests need encoders that produce them.
     */
    boolean allowStreamVersion5ForTesting = false;

    private final EventSizeLimiter sizeLimiter = new EventSizeLimiter(
            problem -> addWarn(problem + " Further occurrences for this field will not be reported."));
    /** Tests only: if false, writes strings of any size, as encoders before 1.6.9 did. */
    boolean limitSizes = true;

    @Override
    public void start() {
        ClassicKryoVersionUtil.checkVersions(getContext());
        // Vanilla streams are unframed and always carry version 0
        if (serializerType == SerializerType.Vanilla && streamVersion != STREAM_VERSION_0) {
            // the default stream version applies to Custom; warn only about an explicit setting
            if (streamVersionExplicitlySet) {
                addWarn("Stream version " + streamVersion + " is not applicable to the Vanilla serializer type. Using stream version "
                        + STREAM_VERSION_0 + " instead.");
            }
            this.streamVersion = STREAM_VERSION_0;
        } else if (serializerType == SerializerType.Custom && streamVersion == STREAM_VERSION_5
                && !allowStreamVersion5ForTesting) {
            // refusing to start would stop the appender from logging: write version 6 instead
            addWarn(STREAM_VERSION_5_WARNING);
            this.streamVersion = STREAM_VERSION_6;
        }
        this.kryo = makeFreshKryo();
        if(kryo == null) {
            addError("Kryo serializer is null");
            return;
        }
        this.eventsInEpoch = 0;
        this.epochAbandoned = false;
        super.start();
    }

    @Override
    public boolean isStateful() {
        return true;
    }

    boolean isFramed() {
        return KryoClassicConstants.isFramed(streamVersion);
    }

    public int getMaxEventsBeforeReset() {
        return maxEventsBeforeReset;
    }

    public void setMaxEventsBeforeReset(int maxEventsBeforeReset) {
        if (maxEventsBeforeReset < 1) {
            throw new IllegalArgumentException("maxEventsBeforeReset must be >= 1");
        }
        this.maxEventsBeforeReset = maxEventsBeforeReset;
    }

    Kryo makeFreshKryo() {
        return KryoBuilder.build(serializerType, streamVersion);
    }

    public void setSerializerType(SerializerType serializerType) {
        this.serializerType = serializerType;
    }

    public SerializerType getSerializerType() {
        return serializerType;
    }

    /**
     * Stream format version written into the header: {@link KryoClassicConstants#STREAM_VERSION_0}
     * for Vanilla, {@link KryoClassicConstants#STREAM_VERSION_6} for Custom
     * ({@link LoggingEventKryoVOSerializerV5}, framed with {@link StreamFrameV6}).
     * Version 6 is the default; there is normally no reason to call this method.
     *
     * <p><strong>Stream version {@link KryoClassicConstants#STREAM_VERSION_5} is deprecated and is no
     * longer written.</strong> If it is set, {@link #start()} logs a warning and writes version 6
     * instead. Version 5 frames carry only a 3-bit CRC covering a few bytes of each event, so
     * damaged events and torn writes can go undetected. Moreover, the version 5 decoders of logback
     * 1.6.7 and 1.6.8 treat any intact event containing {@code STWD} (in a message argument, an MDC
     * value, a thread name) as damage: anyone able to get such a string into a log line can make the
     * events that follow it unreadable to those decoders, up to the end of the epoch or of the whole
     * file.
     * Existing version 5 files can still be read by {@link KryoDecoder}, which no longer has that
     * flaw, provided that {@link KryoDecoder#setTrustedSource(boolean)} is enabled. Decoders that
     * predate version 6 cannot read the files written instead: upgrade them before or together with
     * the writers.
     */
    public void setStreamVersion(int streamVersion) {
        this.streamVersion = (byte) streamVersion;
        this.streamVersionExplicitlySet = true;
    }

    public byte getStreamVersion() {
        return streamVersion;
    }

    /**
     * Stream preamble: magic (4) + version (1) + flags (1), followed for version 6 by a
     * 15-bit CRC seed (2), drawn anew for each header. Written at the start of the stream by
     * the appender, and by {@link #encode(ILoggingEvent)} at each epoch reset.
     */
    @Override
    synchronized public byte[] headerBytes() {
        byte flags = (serializerType == SerializerType.Custom) ? FLAG_CUSTOM_SERIALIZER : 0;
        if (streamVersion == STREAM_VERSION_6) {
            crcSeed = crcSeedSource.getAsInt() & StreamFrameV6.SEED_MASK;
            return new byte[] {
                    STREAM_MAGIC[0], STREAM_MAGIC[1], STREAM_MAGIC[2], STREAM_MAGIC[3],
                    streamVersion,
                    flags,
                    (byte) (crcSeed >>> 8),
                    (byte) crcSeed
            };
        }
        return new byte[] {
                STREAM_MAGIC[0], STREAM_MAGIC[1], STREAM_MAGIC[2], STREAM_MAGIC[3],
                streamVersion,
                flags
        };
    }

    private boolean isV6() {
        return streamVersion == STREAM_VERSION_6;
    }

    private byte[] closeCode() {
        return isV6() ? StreamFrameV6.closeCode(crcSeed) : StreamFrameV5.closeCode();
    }

    @Override
    synchronized public byte[] encode(ILoggingEvent loggingEvent) {
        LoggingEventKryoVO loggerEventKryoVO = new LoggingEventKryoVO(loggingEvent);
        if (limitSizes && serializerType == SerializerType.Custom) {
            sizeLimiter.limit(loggerEventKryoVO);
        }
        if (!isFramed()) {
            output.setPosition(0);
            kryo.writeObject(output, loggerEventKryoVO);
            output.flush();
            return copyOf(buffer, 0, output.position());
        }

        int reserved = isV6() ? StreamFrameV6.MAX_PREFIX : StreamFrameV5.MAX_PREFIX;
        boolean written = false;
        try {
            output.setPosition(reserved);
            kryo.writeObject(output, loggerEventKryoVO);
            output.flush();
            written = true;
        } finally {
            if (!written) {
                abandonEpoch();
            }
        }
        // before the prefix, whose CRC depends on the seed of the new header
        byte[] epochChange = epochAbandoned ? changeEpoch() : NO_BYTES;
        int payloadLen = output.position() - reserved;
        int prefixLen = isV6()
                ? StreamFrameV6.writeEventPrefix(buffer, reserved, payloadLen, crcSeed)
                : StreamFrameV5.writeEventPrefix(buffer, reserved, payloadLen);
        int start = reserved - prefixLen;
        int framedLen = prefixLen + payloadLen;
        eventsInEpoch++;
        byte[] frame = copyOf(buffer, start, framedLen);
        if (eventsInEpoch < maxEventsBeforeReset) {
            return concat(epochChange, frame);
        }
        byte[] out = concat(epochChange, concat(frame, changeEpoch()));
        resetEpoch();
        return out;
    }

    /** Returns the CLOSE of the current epoch and the HEADER of the next one. */
    private byte[] changeEpoch() {
        // the CLOSE belongs to the ending epoch: compute it before headerBytes() draws a new seed
        byte[] close = closeCode();
        byte[] header = headerBytes();
        eventsInEpoch = 0;
        epochAbandoned = false;
        return concat(close, header);
    }

    /**
     * Called when an event could not be encoded, typically because it does not fit in
     * {@link #buffer}. Nothing of it was output, but the deflate stream and the id caches of
     * {@link #kryo} have already changed, so that a decoder could not follow them any more. Hence
     * the next event starts with new serializers, in a new epoch. Only the failed event is lost.
     */
    private void abandonEpoch() {
        kryo = makeFreshKryo();
        // an epoch without events needs no replacement: its header still applies
        epochAbandoned = eventsInEpoch > 0;
    }

    private static byte[] concat(byte[] a, byte[] b) {
        if (a.length == 0) {
            return b;
        }
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static byte[] copyOf(byte[] src, int off, int len) {
        byte[] out = new byte[len];
        System.arraycopy(src, off, out, 0, len);
        return out;
    }

    @Override
    synchronized public byte[] footerBytes() {
        if (isFramed() && eventsInEpoch > 0) {
            byte[] close = closeCode();
            resetEpoch();
            return close;
        }
        resetEpoch();
        return new byte[0];
    }

    private void resetEpoch() {
        eventsInEpoch = 0;
        epochAbandoned = false;
        kryo = makeFreshKryo();
        if (kryo == null) {
            addError("Kryo serializer is null");
        }
    }
}
