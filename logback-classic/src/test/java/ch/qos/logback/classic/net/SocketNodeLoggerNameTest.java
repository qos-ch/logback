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
package ch.qos.logback.classic.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.classic.util.LoggerNameUtil;

/**
 * A client of {@link SimpleSocketServer} picks the name of the logger its events are
 * replayed under. {@link LoggerContext#getLogger(String)} creates and keeps a logger per
 * element of that name, so an over long name must not reach the hierarchy.
 */
public class SocketNodeLoggerNameTest {

    private LoggerContext senderContext;
    private LoggerContext receiverContext;
    private ServerSocket serverSocket;

    @BeforeEach
    public void setUp() throws Exception {
        senderContext = new LoggerContext();
        senderContext.setMDCAdapter(new LogbackMDCAdapter());
        receiverContext = new LoggerContext();
        receiverContext.setMDCAdapter(new LogbackMDCAdapter());
        serverSocket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    }

    @AfterEach
    public void tearDown() throws Exception {
        serverSocket.close();
        senderContext.stop();
        receiverContext.stop();
    }

    @Test
    public void overLongLoggerNameDoesNotCreateLoggers() throws Exception {
        String hostileName = dottedName(1000);
        int sizeBeforeEvent = replay(hostileName);

        assertNull(receiverContext.exists(hostileName));
        assertEquals(sizeBeforeEvent, receiverContext.getLoggerList().size());
    }

    @Test
    public void loggerNameOfUsualLengthIsHonored() throws Exception {
        replay("com.foo.Bar");

        assertNotNull(receiverContext.exists("com.foo.Bar"));
    }

    /**
     * Sends one event named {@code loggerName} to a {@link SocketNode} reading the other end
     * of a loopback connection, and returns the number of loggers the receiving context held
     * before the event was read.
     */
    private int replay(String loggerName) throws Exception {
        byte[] wire = serialize(loggerName);

        Socket client = new Socket(serverSocket.getInetAddress(), serverSocket.getLocalPort());
        try {
            Socket accepted = serverSocket.accept();
            client.getOutputStream().write(wire);
            client.getOutputStream().flush();
            client.shutdownOutput();

            SocketNode socketNode = new SocketNode(new SimpleSocketServer(receiverContext, 0), accepted,
                    receiverContext);
            // the SocketNode constructor adds loggers of its own, so count after it
            int sizeBeforeEvent = receiverContext.getLoggerList().size();
            // returns once the client end is at EOF
            socketNode.run();
            return sizeBeforeEvent;
        } finally {
            client.close();
        }
    }

    private byte[] serialize(String loggerName) throws Exception {
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName(loggerName);
        event.setLevel(Level.INFO);
        event.setMessage("hello");
        event.setThreadName("sender");
        event.setLoggerContext(senderContext);
        event.setTimeStamp(System.currentTimeMillis());

        Serializable vo = new LoggingEventPreSerializationTransformer().transform(event);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ObjectOutputStream oos = new ObjectOutputStream(bos);
        oos.writeObject(vo);
        oos.flush();
        return bos.toByteArray();
    }

    /**
     * @return a name of {@code elements} single character elements, longer than
     *         {@link LoggerNameUtil#MAX_FOREIGN_LOGGER_NAME_LENGTH}
     */
    private static String dottedName(int elements) {
        return "a.".repeat(elements - 1) + "a";
    }
}
