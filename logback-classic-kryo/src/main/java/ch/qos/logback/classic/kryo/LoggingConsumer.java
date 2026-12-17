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

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.util.LoggerNameUtil;
import ch.qos.logback.core.status.WarnStatus;

import java.util.function.Consumer;

class LoggingConsumer implements Consumer<LoggingEventKryoVO> {
    LoggerContext loggerContext;
    private boolean loggerNameRejectionReported = false;

    LoggingConsumer(LoggerContext loggerContext) {
        this.loggerContext = loggerContext;
    }

    @Override
    public void accept(LoggingEventKryoVO eventKryoVO) {
        // getLogger() creates and keeps a logger for each element of the name, so a name
        // coming from the stream is bounded before it reaches the hierarchy.
        String loggerName = eventKryoVO.getLoggerName();
        if (!LoggerNameUtil.isAcceptableForeignLoggerName(loggerName)) {
            reportLoggerNameRejection(loggerName);
            return;
        }
        Logger logger = loggerContext.getLogger(loggerName);
        logger.callAppenders(eventKryoVO);
    }

    private void reportLoggerNameRejection(String loggerName) {
        if (loggerNameRejectionReported) {
            return;
        }
        loggerNameRejectionReported = true;
        int length = (loggerName == null) ? -1 : loggerName.length();
        loggerContext.getStatusManager()
                .add(new WarnStatus("Discarding decoded event(s) whose logger name is null or longer than "
                        + LoggerNameUtil.MAX_FOREIGN_LOGGER_NAME_LENGTH + " characters. Length was " + length + ".",
                        this));
    }

}
