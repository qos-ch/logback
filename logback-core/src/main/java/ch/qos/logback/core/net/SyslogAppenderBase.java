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
package ch.qos.logback.core.net;

import java.io.IOException;
import java.io.OutputStream;
import java.net.PortUnreachableException;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;

import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.CoreConstants;
import ch.qos.logback.core.Layout;

/**
 * Base class for SyslogAppender.
 * 
 * @author Ceki G&uuml;lc&uuml;
 * 
 * @param <E>
 */
public abstract class SyslogAppenderBase<E> extends AppenderBase<E> {

    final static String SYSLOG_LAYOUT_URL = CoreConstants.CODES_URL + "#syslog_layout";
    final static int MAX_MESSAGE_SIZE_LIMIT = 65000;

    Layout<E> layout;
    String facilityStr;
    String syslogHost;
    protected String suffixPattern;
    SyslogOutputStream sos;
    int port = SyslogConstants.SYSLOG_PORT;
    int maxMessageSize;
    Charset charset;
    boolean portUnreachableReported = false;

    public void start() {
        int errorCount = 0;
        portUnreachableReported = false;
        if (facilityStr == null) {
            addError("The Facility option is mandatory");
            errorCount++;
        }

        if (charset == null) {
            // Using defaultCharset() preserves the previous behavior when String.getBytes()
            // was
            // called without arguments
            charset = Charset.defaultCharset();
        }

        try {
            sos = createOutputStream();
            if (sos.getConnectException() != null) {
                addWarn("Failed to connect datagram socket to [" + syslogHost + ":" + port
                        + "]. Falling back to an unconnected socket.", sos.getConnectException());
            }

            final int systemDatagramSize = sos.getSendBufferSize();
            if (maxMessageSize == 0) {
                maxMessageSize = Math.min(systemDatagramSize, MAX_MESSAGE_SIZE_LIMIT);
                addInfo("Defaulting maxMessageSize to [" + maxMessageSize + "]");
            } else if (maxMessageSize > systemDatagramSize) {
                addWarn("maxMessageSize of [" + maxMessageSize
                        + "] is larger than the system defined datagram size of [" + systemDatagramSize + "].");
                addWarn("This may result in dropped logs.");
            }
        } catch (UnknownHostException e) {
            addError("Could not create SyslogWriter", e);
            errorCount++;
        } catch (SocketException e) {
            addWarn("Failed to bind to a random datagram socket. Will try to reconnect later.", e);
        }

        if (layout == null) {
            layout = buildLayout();
        }

        if (errorCount == 0) {
            super.start();
        }
    }

    abstract public SyslogOutputStream createOutputStream() throws UnknownHostException, SocketException;

    abstract public Layout<E> buildLayout();

    abstract public int getSeverityForEvent(Object eventObject);

    @Override
    protected void append(E eventObject) {
        if (!isStarted()) {
            return;
        }

        try {
            String msg = layout.doLayout(eventObject);
            if (msg == null) {
                return;
            }
            sos.write(encodeWithinMaxMessageSize(msg));
            sos.flush();
            postProcess(eventObject, sos);
        } catch (PortUnreachableException pue) {
            // the syslog host may be temporarily down, report only once to avoid flooding
            if (!portUnreachableReported) {
                portUnreachableReported = true;
                addWarn("Syslog host [" + syslogHost + ":" + port
                        + "] appears unreachable. Further such warnings will be suppressed.", pue);
            }
        } catch (IOException ioe) {
            addError("Failed to send diagram to " + syslogHost, ioe);
        }
    }

    protected void postProcess(Object event, OutputStream sw) {

    }

    /**
     * Encodes one syslog message with the configured charset, keeping at most
     * {@link #getMaxMessageSize() maxMessageSize} bytes.
     *
     * <p>
     * A datagram carries encoded bytes, so the limit is applied after encoding.
     * Truncation falls on a character boundary, never inside a multi-byte
     * character.
     * </p>
     *
     * @param msg the message to encode, not null
     * @return the encoded message, at most <b>maxMessageSize</b> bytes long
     * @since 1.6.9
     */
    protected byte[] encodeWithinMaxMessageSize(String msg) {
        byte[] bytes = msg.getBytes(charset);
        if (bytes.length <= maxMessageSize) {
            return bytes;
        }

        CharsetEncoder encoder = charset.newEncoder().onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        ByteBuffer out = ByteBuffer.allocate(maxMessageSize);
        // the encoder stops on the last character which fits in out
        encoder.encode(CharBuffer.wrap(msg), out, true);
        encoder.flush(out);
        out.flip();
        byte[] truncated = new byte[out.remaining()];
        out.get(truncated);
        return truncated;
    }

    /**
     * Returns the integer value corresponding to the named syslog facility.
     * 
     * @throws IllegalArgumentException if the facility string is not recognized
     */
    static public int facilityStringToint(String facilityStr) {
        if ("KERN".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_KERN;
        } else if ("USER".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_USER;
        } else if ("MAIL".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_MAIL;
        } else if ("DAEMON".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_DAEMON;
        } else if ("AUTH".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_AUTH;
        } else if ("SYSLOG".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_SYSLOG;
        } else if ("LPR".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_LPR;
        } else if ("NEWS".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_NEWS;
        } else if ("UUCP".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_UUCP;
        } else if ("CRON".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_CRON;
        } else if ("AUTHPRIV".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_AUTHPRIV;
        } else if ("FTP".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_FTP;
        } else if ("NTP".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_NTP;
        } else if ("AUDIT".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_AUDIT;
        } else if ("ALERT".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_ALERT;
        } else if ("CLOCK".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_CLOCK;
        } else if ("LOCAL0".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_LOCAL0;
        } else if ("LOCAL1".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_LOCAL1;
        } else if ("LOCAL2".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_LOCAL2;
        } else if ("LOCAL3".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_LOCAL3;
        } else if ("LOCAL4".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_LOCAL4;
        } else if ("LOCAL5".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_LOCAL5;
        } else if ("LOCAL6".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_LOCAL6;
        } else if ("LOCAL7".equalsIgnoreCase(facilityStr)) {
            return SyslogConstants.LOG_LOCAL7;
        } else {
            throw new IllegalArgumentException(facilityStr + " is not a valid syslog facility string");
        }
    }

    /**
     * Returns the value of the <b>SyslogHost</b> option.
     */
    public String getSyslogHost() {
        return syslogHost;
    }

    /**
     * The <b>SyslogHost</b> option is the name of the syslog host where log
     * output should go.
     * 
     * <b>WARNING</b> If the SyslogHost is not set, then this appender will fail.
     */
    public void setSyslogHost(String syslogHost) {
        this.syslogHost = syslogHost;
    }

    /**
     * Returns the string value of the <b>Facility</b> option.
     * 
     * See {@link #setFacility} for the set of allowed values.
     */
    public String getFacility() {
        return facilityStr;
    }

    /**
     * The <b>Facility</b> option must be set one of the strings KERN, USER, MAIL,
     * DAEMON, AUTH, SYSLOG, LPR, NEWS, UUCP, CRON, AUTHPRIV, FTP, NTP, AUDIT,
     * ALERT, CLOCK, LOCAL0, LOCAL1, LOCAL2, LOCAL3, LOCAL4, LOCAL5, LOCAL6, LOCAL7.
     * Case is not important.
     * 
     * <p>
     * See {@link ch.qos.logback.core.net.SyslogConstants SyslogConstants} and RFC
     * 3164 for more information about the <b>Facility</b> option.
     */
    public void setFacility(String facilityStr) {
        if (facilityStr != null) {
            facilityStr = facilityStr.trim();
        }
        this.facilityStr = facilityStr;
    }

    /**
     * 
     * @return
     */
    public int getPort() {
        return port;
    }

    /**
     * The port number on the syslog server to connect to. Normally, you would not
     * want to change the default value, that is 514.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public int getMaxMessageSize() {
        return maxMessageSize;
    }

    /**
     * Maximum size for the syslog message, in bytes of its encoded form; messages
     * longer than this are truncated on a character boundary. Left unset, it
     * defaults to the send buffer size of the datagram socket, capped at 65000
     * (which is near the maximum for syslog-over-UDP).
     */
    public void setMaxMessageSize(int maxMessageSize) {
        this.maxMessageSize = maxMessageSize;
    }

    public Layout<E> getLayout() {
        return layout;
    }

    public void setLayout(Layout<E> layout) {
        addWarn("The layout of a SyslogAppender cannot be set directly. See also " + SYSLOG_LAYOUT_URL);
    }

    @Override
    public void stop() {
        super.stop();
        if (sos != null) {
            sos.close();
            sos = null;
        }
    }

    /**
     * See {@link #setSuffixPattern #setSuffixPattern(String)}.
     * 
     * @return
     */
    public String getSuffixPattern() {
        return suffixPattern;
    }

    /**
     * The <b>suffixPattern</b> option specifies the format of the non-standardized
     * part of the message sent to the syslog server.
     * 
     * @param suffixPattern
     */
    public void setSuffixPattern(String suffixPattern) {
        this.suffixPattern = suffixPattern;
    }

    /**
     * Returns the Charset used to encode String messages into byte sequences when
     * writing to syslog.
     */
    public Charset getCharset() {
        return charset;
    }

    /**
     * The Charset to use when encoding messages into byte sequences.
     *
     * @param charset
     */
    public void setCharset(Charset charset) {
        this.charset = charset;
    }
}
