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
package ch.qos.logback.core.net.ssl;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;

import javax.net.ssl.HandshakeCompletedListener;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

public class ConfigurableSSLSocketFactoryTest {

    static class RecordingSSLSocket extends SSLSocket {

        boolean closed = false;

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return new String[] { "TLS_AES_128_GCM_SHA256" };
        }

        @Override
        public String[] getEnabledCipherSuites() {
            return new String[] { "TLS_AES_128_GCM_SHA256" };
        }

        @Override
        public void setEnabledCipherSuites(String[] suites) {
        }

        @Override
        public String[] getSupportedProtocols() {
            return new String[] { "TLSv1.2", "TLSv1.3" };
        }

        @Override
        public String[] getEnabledProtocols() {
            return new String[] { "TLSv1.2" };
        }

        @Override
        public void setEnabledProtocols(String[] protocols) {
        }

        @Override
        public SSLSession getSession() {
            return null;
        }

        @Override
        public void addHandshakeCompletedListener(HandshakeCompletedListener listener) {
        }

        @Override
        public void removeHandshakeCompletedListener(HandshakeCompletedListener listener) {
        }

        @Override
        public void startHandshake() throws IOException {
        }

        @Override
        public void setUseClientMode(boolean mode) {
        }

        @Override
        public boolean getUseClientMode() {
            return true;
        }

        @Override
        public void setNeedClientAuth(boolean need) {
        }

        @Override
        public boolean getNeedClientAuth() {
            return false;
        }

        @Override
        public void setWantClientAuth(boolean want) {
        }

        @Override
        public boolean getWantClientAuth() {
            return false;
        }

        @Override
        public void setEnableSessionCreation(boolean flag) {
        }

        @Override
        public boolean getEnableSessionCreation() {
            return true;
        }
    }

    static class RecordingSSLSocketFactory extends SSLSocketFactory {

        RecordingSSLSocket lastCreated;

        private RecordingSSLSocket createRecordingSocket() {
            lastCreated = new RecordingSSLSocket();
            return lastCreated;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return new String[0];
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return new String[0];
        }

        @Override
        public Socket createSocket(Socket socket, String host, int port, boolean autoClose) throws IOException {
            return createRecordingSocket();
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return createRecordingSocket();
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return createRecordingSocket();
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return createRecordingSocket();
        }

        @Override
        public Socket createSocket(InetAddress host, int port, InetAddress localHost, int localPort) throws IOException {
            return createRecordingSocket();
        }
    }

    static class ThrowingParameters extends SSLParametersConfiguration {
        @Override
        public void configure(SSLConfigurable socket) {
            throw new IllegalArgumentException("unsupported protocol");
        }
    }

    static class NoOpParameters extends SSLParametersConfiguration {
        @Override
        public void configure(SSLConfigurable socket) {
        }
    }

    @Test
    public void createSocketByHostClosesSocketWhenConfigurationFails() throws Exception {
        RecordingSSLSocketFactory delegate = new RecordingSSLSocketFactory();
        ConfigurableSSLSocketFactory factory = new ConfigurableSSLSocketFactory(new ThrowingParameters(), delegate);
        assertThrows(IllegalArgumentException.class, () -> factory.createSocket("localhost", 443));
        assertTrue(delegate.lastCreated.closed);
        assertTrue(delegate.lastCreated.isClosed());
    }

    @Test
    public void createSocketByAddressClosesSocketWhenConfigurationFails() throws Exception {
        RecordingSSLSocketFactory delegate = new RecordingSSLSocketFactory();
        ConfigurableSSLSocketFactory factory = new ConfigurableSSLSocketFactory(new ThrowingParameters(), delegate);
        assertThrows(IllegalArgumentException.class,
                () -> factory.createSocket(InetAddress.getLoopbackAddress(), 443));
        assertTrue(delegate.lastCreated.closed);
    }

    @Test
    public void createSocketByHostWithLocalAddressClosesSocketWhenConfigurationFails() throws Exception {
        RecordingSSLSocketFactory delegate = new RecordingSSLSocketFactory();
        ConfigurableSSLSocketFactory factory = new ConfigurableSSLSocketFactory(new ThrowingParameters(), delegate);
        assertThrows(IllegalArgumentException.class, () -> factory.createSocket("localhost", 443,
                InetAddress.getLoopbackAddress(), 0));
        assertTrue(delegate.lastCreated.closed);
    }

    @Test
    public void createSocketByAddressWithLocalAddressClosesSocketWhenConfigurationFails() throws Exception {
        RecordingSSLSocketFactory delegate = new RecordingSSLSocketFactory();
        ConfigurableSSLSocketFactory factory = new ConfigurableSSLSocketFactory(new ThrowingParameters(), delegate);
        assertThrows(IllegalArgumentException.class, () -> factory.createSocket(InetAddress.getLoopbackAddress(), 443,
                InetAddress.getLoopbackAddress(), 0));
        assertTrue(delegate.lastCreated.closed);
    }

    @Test
    public void createSocketReturnsUnclosedSocketWhenConfigurationSucceeds() throws Exception {
        RecordingSSLSocketFactory delegate = new RecordingSSLSocketFactory();
        ConfigurableSSLSocketFactory factory = new ConfigurableSSLSocketFactory(new NoOpParameters(), delegate);
        Socket socket = factory.createSocket("localhost", 443);
        assertSame(delegate.lastCreated, socket);
        assertFalse(delegate.lastCreated.closed);
    }

    @Test
    public void createSocketAppliesRealConfigurationAndReturnsUnclosedSocket() throws Exception {
        RecordingSSLSocketFactory delegate = new RecordingSSLSocketFactory();
        SSLParametersConfiguration parameters = new SSLParametersConfiguration();
        parameters.setContext(new ch.qos.logback.core.ContextBase());
        ConfigurableSSLSocketFactory factory = new ConfigurableSSLSocketFactory(parameters, delegate);
        Socket socket = factory.createSocket("localhost", 443);
        assertSame(delegate.lastCreated, socket);
        assertFalse(delegate.lastCreated.closed);
    }
}
