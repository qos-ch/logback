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

import com.esotericsoftware.kryo.kryo5.Kryo;
import com.esotericsoftware.kryo.kryo5.io.Input;
import com.esotericsoftware.kryo.kryo5.io.Output;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.GZIPOutputStream;

import static ch.qos.logback.classic.kryo.KryoClassicConstants.MAX_DECOMPRESSED_STRING_SIZE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class SingleItemCompressingStringSerializerTest {

    private Kryo kryo;
    private SingleItemCompressingStringSerializer serializer;

    @BeforeEach
    public void setUp() {
        serializer = new SingleItemCompressingStringSerializer(256);
        kryo = new Kryo();
    }

    @Test
    public void roundTripShortAndLong() {
        assertThat(writeThenRead("hello")).isEqualTo("hello");
        String longVal = "y".repeat(400);
        assertThat(writeThenRead(longVal)).isEqualTo(longVal);
        assertThat(writeThenRead("日本語".repeat(100))).isEqualTo("日本語".repeat(100));
    }

    @Test
    public void longNewEntryIsCompressedWhenEffective() {
        Output out = new Output(2048, -1);
        serializer.write(kryo, out, "y".repeat(400));
        out.flush();
        byte[] bytes = out.toBytes();
        assertThat(bytes[2]).isEqualTo(SingleItemCompressingStringSerializer.COMPRESSED);
    }

    @Test
    public void stringAtTheFrameLimitRoundTrips() {
        String atLimit = "a".repeat(KryoEncoder.MAX_BUFFER_SIZE - 16);
        assertThat(writeThenRead(atLimit)).isEqualTo(atLimit);
    }

    @Test
    public void stringLongerThanAnEventFrameRoundTrips() {
        // only the compressed size is limited by the encoder's buffer
        String value = "a".repeat(MAX_DECOMPRESSED_STRING_SIZE);
        assertThat(writeThenRead(value)).isEqualTo(value);
    }

    @Test
    public void memberExpandingBeyondTheLimitIsRejected() throws IOException {
        byte[] record = compressedRecord(gzipZeros(MAX_DECOMPRESSED_STRING_SIZE + 1));
        assertThat(record.length).isLessThan(1024);

        SingleItemCompressingStringSerializer reader = new SingleItemCompressingStringSerializer(256);
        assertThatThrownBy(() -> reader.read(kryo, new Input(record), String.class))
                .hasRootCauseMessage("Gzip member expands beyond " + MAX_DECOMPRESSED_STRING_SIZE + " bytes");
    }

    @Test
    public void memberLongerThanAnEventFrameIsRejected() {
        int compressedLength = KryoEncoder.MAX_BUFFER_SIZE + 1;
        Output out = new Output(64, -1);
        out.writeBytes(newEntryHeader());
        out.writeByte(SingleItemCompressingStringSerializer.COMPRESSED);
        out.writeInt(compressedLength);
        out.flush();

        SingleItemCompressingStringSerializer reader = new SingleItemCompressingStringSerializer(256);
        assertThatThrownBy(() -> reader.read(kryo, new Input(out.toBytes()), String.class))
                .hasMessage("Gzip member length out of range: " + compressedLength);
    }

    /** The 2-byte entry header of a new entry with id 1, as the writer emits it. */
    private static byte[] newEntryHeader() {
        Output out = new Output(512, -1);
        new SingleItemCompressingStringSerializer(256).write(new Kryo(), out, "x");
        out.flush();
        byte[] bytes = out.toBytes();
        return new byte[] { bytes[0], bytes[1] };
    }

    private static byte[] compressedRecord(byte[] gzipMember) {
        Output out = new Output(gzipMember.length + 32, -1);
        out.writeBytes(newEntryHeader());
        out.writeByte(SingleItemCompressingStringSerializer.COMPRESSED);
        out.writeInt(gzipMember.length);
        out.writeBytes(gzipMember);
        out.flush();
        return out.toBytes();
    }

    private static byte[] gzipZeros(int length) throws IOException {
        ByteArrayOutputStream sink = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(sink)) {
            byte[] zeros = new byte[8192];
            int written = 0;
            while (written < length) {
                int len = Math.min(zeros.length, length - written);
                gzip.write(zeros, 0, len);
                written += len;
            }
        }
        return sink.toByteArray();
    }

    private String writeThenRead(String value) {
        Output out = new Output(4096, -1);
        serializer.write(kryo, out, value);
        out.flush();
        SingleItemCompressingStringSerializer reader = new SingleItemCompressingStringSerializer(256);
        return reader.read(kryo, new Input(out.toBytes()), String.class);
    }
}
