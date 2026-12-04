package com.cris.customerportal.config;

import ch.qos.logback.classic.LoggerContext;
import org.slf4j.ILoggerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;

/**
 * Startup diagnostic: logs the resolved log folder (LOG_PATH from logback-spring.xml,
 * i.e. /switch/applogs/WEBAPPI/FreightCode/&lt;LOG_INSTANCE or HOSTNAME&gt;) and checks that it is writable.
 */
@Component
public class LogFileStartupVerifier implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(LogFileStartupVerifier.class);

    @Override
    public void run(ApplicationArguments args) {
        String logPath = resolveLogPath();
        if (logPath == null) {
            LOGGER.warn("LOG_PATH is not defined in the logback context; skipping log directory verification");
            return;
        }

        LOGGER.info("Verifying application log directory: {}", logPath);
        File logDir = new File(logPath);

        if (!logDir.exists() && !logDir.mkdirs() && !logDir.exists()) {
            LOGGER.error("CRITICAL: Failed to create log directory: {}. "
                    + "Ensure the WebLogic OS user has write permission on its parent, e.g. "
                    + "sudo chown -R <weblogic_user>:<group> /switch/applogs/WEBAPP/FreightCode && sudo chmod -R 775 /switch/applogs/WEBAPP/FreightCode",
                    logPath);
            return;
        }

        if (!logDir.canWrite()) {
            LOGGER.error("CRITICAL: Log directory exists but is NOT writable: {}. Fix permissions using: sudo chmod -R 775 {}",
                    logPath, logPath);
            return;
        }

        File testFile = new File(logDir, ".log_verify_test");
        try {
            if (testFile.createNewFile()) {
                testFile.delete();
            }
            LOGGER.info("Log directory write verification PASSED: {}", logPath);
        } catch (IOException e) {
            LOGGER.warn("Log directory test file creation failed: {}. Logging may fail if permissions are restricted.",
                    e.getMessage());
        }
    }

    private String resolveLogPath() {
        ILoggerFactory factory = LoggerFactory.getILoggerFactory();
        if (factory instanceof LoggerContext) {
            String value = ((LoggerContext) factory).getProperty("LOG_PATH");
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return null;
    }
}
