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

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.FileAppender;
import ch.qos.logback.core.status.OnConsoleStatusListener;
import ch.qos.logback.core.status.Status;
import ch.qos.logback.core.status.testUtil.StatusChecker;
import ch.qos.logback.core.testUtil.RandomUtil;
import ch.qos.logback.core.util.StatusListenerConfigHelper;
import com.esotericsoftware.kryo.kryo5.Serializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static ch.qos.logback.core.kryo.KryoCoreConstants.KRYO_UNSAFE_PROPERTY_KEY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class KryoEncoderTest {


    ///KryoEncoder.SerializerType serializerType = KryoEncoder.SerializerType.Vanilla;
    //byte streamVersion = KryoClassicConstants.STREAM_VERSION;

    LoggerContext loggerContext = new LoggerContext();
    int diff = RandomUtil.getPositiveInt();
    LogbackMDCAdapter logbackMDCAdapter = new LogbackMDCAdapter();

    static Stream<Arguments> kryoFactories() {
        return Stream.of(
                Arguments.of("Vanilla",  KryoEncoder.SerializerType.Vanilla, KryoClassicConstants.STREAM_VERSION_0),
                Arguments.of("V6", KryoEncoder.SerializerType.Custom, KryoClassicConstants.STREAM_VERSION_6)
        );
    }

    @BeforeAll
    public static void beforeAll() {
        System.setProperty(KRYO_UNSAFE_PROPERTY_KEY, "false");
    }

    @AfterAll
    public static void afterAll() {
        System.clearProperty(KRYO_UNSAFE_PROPERTY_KEY);
    }



    @BeforeEach
    public void setUp() {
        loggerContext.setName("KryoEncoderTest");
        loggerContext.setMDCAdapter(logbackMDCAdapter);
        StatusListenerConfigHelper.addOnConsoleListenerInstance(loggerContext, new OnConsoleStatusListener());
    }

    FileAppender<ILoggingEvent> setupFileAppender(String filename, KryoEncoder.SerializerType serializerType, byte streamVersion) {
        FileAppender<ILoggingEvent> fileAppender = new FileAppender<>();
        fileAppender.setContext(loggerContext);
        fileAppender.setName("FILE");
        fileAppender.setFile(filename);

        KryoEncoder kryoEncoder = new KryoEncoder();
        kryoEncoder.setSerializerType(serializerType);
        kryoEncoder.setStreamVersion(streamVersion);
        kryoEncoder.setContext(loggerContext);
        kryoEncoder.start();

        fileAppender.setEncoder(kryoEncoder);
        fileAppender.start();

        return fileAppender;

    }

    @ParameterizedTest(name = "Encoder {0}")
    @MethodSource("kryoFactories")
    public void testEncode(String label,  KryoEncoder.SerializerType serializerType,byte streamVersion) throws IOException {
        runEncodeDecodeRoundTrip(label, serializerType, streamVersion);
    }


    void runEncodeDecodeRoundTrip(String label, KryoEncoder.SerializerType serializerType, byte streamVersion) throws IOException {
        Logger logger = loggerContext.getLogger(KryoEncoderTest.class);

        String filename = KryoClassicTestConstants.TEST_OUTPUT_DIR_PREFIX + diff + "/" + label + ".kryo";
        List<LoggingEventKryoVO> witnessList = new ArrayList<>();

        FileAppender<ILoggingEvent> appender = setupFileAppender(filename, serializerType, streamVersion);

        final String message = "TEST MESSAGE {}";

        for (int i = 0; i < 1; i++) {
            Object[] argArray = new Object[]{i};
            LoggingEvent loggingEvent = new LoggingEvent("x", logger, Level.INFO, message,  null, argArray);
            LoggingEventKryoVO loggerEventKryoVO = new LoggingEventKryoVO(loggingEvent);
            appender.doAppend(loggingEvent);
            witnessList.add(loggerEventKryoVO);
        }
        appender.stop();


        verify(filename, witnessList, serializerType, streamVersion);

    }



    void verify(String filename, List<LoggingEventKryoVO> witnessList, KryoEncoder.SerializerType serializerType, byte streamVersion) throws IOException {
        KryoDecoder decoder = new KryoDecoder(new File(filename));
        decoder.setTrustedSource(serializerType == KryoEncoder.SerializerType.Vanilla);
        assertEquals(serializerType, decoder.getSerializerType());
        assertEquals(streamVersion, decoder.getStreamVersion());
        List<LoggingEventKryoVO> list =  decoder.decodeAsList();

        assertEquals(witnessList.size(), list.size());

        for (int i = 0; i < witnessList.size(); i++) {

            LoggingEventKryoVO expected = witnessList.get(i);
            LoggingEventKryoVO actual = list.get(i);
            System.out.println("expected[" + i + "]=" + expected);
            System.out.println("actual[" + i + "]=" + actual);

            assertEquals(expected, actual, "at index " + i);

        }

        assertEquals(witnessList, list);

        Serializer<LoggingEventKryoVO> serializer = decoder.kryo.getSerializer(LoggingEventKryoVO.class);
        if (serializer instanceof FieldByteAccumulatorAware) {
            FieldByteAccumulatorAware aware = (FieldByteAccumulatorAware) serializer;
            assertTrue(aware.getFieldByteAccumulator().total() > 0,
                    "field byte accumulator should retain totals after decode");
        }
    }

    @Test
    public void v6FramesEventsAndResetsEpoch() throws IOException {
        Logger logger = loggerContext.getLogger(KryoEncoderTest.class);
        String filename = KryoClassicTestConstants.TEST_OUTPUT_DIR_PREFIX + diff + "/V6-framed.kryo";
        java.nio.file.Files.createDirectories(java.nio.file.Path.of(filename).getParent());

        FileAppender<ILoggingEvent> fileAppender = new FileAppender<>();
        fileAppender.setContext(loggerContext);
        fileAppender.setName("FILE");
        fileAppender.setFile(filename);

        KryoEncoder encoder = new KryoEncoder();
        encoder.setSerializerType(KryoEncoder.SerializerType.Custom);
        encoder.setMaxEventsBeforeReset(4);
        // a fixed seed makes every CLOSE frame identical, so that they can be counted
        final int seed = 0x1234;
        encoder.crcSeedSource = () -> seed;
        encoder.setContext(loggerContext);
        encoder.start();

        fileAppender.setEncoder(encoder);
        fileAppender.start();

        List<LoggingEventKryoVO> witnessList = new ArrayList<>();
        final int n = 9;
        for (int i = 0; i < n; i++) {
            LoggingEvent loggingEvent = new LoggingEvent("x", logger, Level.INFO,
                    "TEST MESSAGE {}", null, new Object[]{i});
            fileAppender.doAppend(loggingEvent);
            witnessList.add(new LoggingEventKryoVO(loggingEvent));
        }
        fileAppender.stop();

        byte[] fileBytes = java.nio.file.Files.readAllBytes(java.nio.file.Path.of(filename));
        assertEquals(3, StreamFrameV5.countOccurrences(fileBytes, StreamFrameV6.closeCode(seed)));
        assertEquals(3, StreamFrameV5.countOccurrences(fileBytes, KryoClassicConstants.STREAM_MAGIC));

        verify(filename, witnessList, KryoEncoder.SerializerType.Custom,
                KryoClassicConstants.STREAM_VERSION_6);
    }

    static final String VERSION_5_DEPRECATED = "Stream version 5 is deprecated";

    private KryoEncoder startCustomEncoder(Integer explicitStreamVersion) {
        KryoEncoder encoder = new KryoEncoder();
        encoder.setContext(loggerContext);
        if (explicitStreamVersion != null) {
            encoder.setStreamVersion(explicitStreamVersion);
        }
        encoder.start();
        assertTrue(encoder.isStarted());
        return encoder;
    }

    @Test
    public void defaultIsCustomStreamVersion6WithoutWarning() {
        KryoEncoder encoder = startCustomEncoder(null);

        assertEquals(KryoEncoder.SerializerType.Custom, encoder.getSerializerType());
        assertEquals(KryoClassicConstants.STREAM_VERSION_6, encoder.getStreamVersion());
        byte[] header = encoder.headerBytes();
        assertEquals(StreamFrameV6.HEADER_SIZE, header.length);
        assertEquals(KryoClassicConstants.STREAM_VERSION_6, header[4]);
        new StatusChecker(loggerContext).assertIsWarningOrErrorFree();
    }

    @Test
    public void explicitStreamVersion6HasNoWarning() {
        KryoEncoder encoder = startCustomEncoder((int) KryoClassicConstants.STREAM_VERSION_6);

        assertEquals(KryoClassicConstants.STREAM_VERSION_6, encoder.getStreamVersion());
        new StatusChecker(loggerContext).assertIsWarningOrErrorFree();
    }

    @Test
    public void explicitStreamVersion5IsReplacedBy6WithWarning() {
        KryoEncoder encoder = startCustomEncoder((int) KryoClassicConstants.STREAM_VERSION_5);

        assertEquals(KryoClassicConstants.STREAM_VERSION_6, encoder.getStreamVersion());
        byte[] header = encoder.headerBytes();
        assertEquals(StreamFrameV6.HEADER_SIZE, header.length);
        assertEquals(KryoClassicConstants.STREAM_VERSION_6, header[4]);
        new StatusChecker(loggerContext).assertContainsMatch(Status.WARN, VERSION_5_DEPRECATED);
    }

    /** Vanilla ignores the stream version: setting 5 there warns about that, not about deprecation. */
    @Test
    public void vanillaWithStreamVersion5HasNoDeprecationWarning() {
        startVanillaEncoder((int) KryoClassicConstants.STREAM_VERSION_5);

        new StatusChecker(loggerContext).assertNoMatch(VERSION_5_DEPRECATED);
    }

    static final String VANILLA_VERSION_WARNING = "Stream version 5 is not applicable to the Vanilla serializer type";

    private KryoEncoder startVanillaEncoder(Integer explicitStreamVersion) {
        KryoEncoder encoder = new KryoEncoder();
        encoder.setContext(loggerContext);
        encoder.setSerializerType(KryoEncoder.SerializerType.Vanilla);
        if (explicitStreamVersion != null) {
            encoder.setStreamVersion(explicitStreamVersion);
        }
        encoder.start();
        assertTrue(encoder.isStarted());
        return encoder;
    }

    @Test
    public void vanillaWithExplicitStreamVersionIsSanitizedWithWarning() {
        KryoEncoder encoder = startVanillaEncoder((int) KryoClassicConstants.STREAM_VERSION_5);

        assertEquals(KryoClassicConstants.STREAM_VERSION_0, encoder.getStreamVersion());
        assertEquals(KryoClassicConstants.STREAM_VERSION_0, encoder.headerBytes()[4]);
        StatusChecker checker = new StatusChecker(loggerContext);
        checker.assertContainsMatch(Status.WARN, VANILLA_VERSION_WARNING);
    }

    @Test
    public void vanillaWithDefaultStreamVersionIsSanitizedWithoutWarning() {
        KryoEncoder encoder = startVanillaEncoder(null);

        assertEquals(KryoClassicConstants.STREAM_VERSION_0, encoder.getStreamVersion());
        assertEquals(KryoClassicConstants.STREAM_VERSION_0, encoder.headerBytes()[4]);
        new StatusChecker(loggerContext).assertIsWarningOrErrorFree();
    }

    @Test
    public void vanillaWithExplicitStreamVersion0HasNoWarning() {
        KryoEncoder encoder = startVanillaEncoder((int) KryoClassicConstants.STREAM_VERSION_0);

        assertEquals(KryoClassicConstants.STREAM_VERSION_0, encoder.getStreamVersion());
        new StatusChecker(loggerContext).assertIsWarningOrErrorFree();
    }
}
