package com.cris.customerportal.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

class LoggerNameDiscriminatorTest {

    private final LoggerNameDiscriminator discriminator = new LoggerNameDiscriminator();

    @Test
    void routesLoggerNamesToPackageFolders() {
        assertEquals("controller/CustomerController",
                discriminatingValue("com.cris.customerportal.controller.CustomerController"));
        assertEquals("service/CustomerServiceImpl",
                discriminatingValue("com.cris.customerportal.service.CustomerServiceImpl"));
        assertEquals("repository/CustomerRepository",
                discriminatingValue("com.cris.customerportal.repository.CustomerRepository"));
        assertEquals("CustomerPortalApplication",
                discriminatingValue("com.cris.customerportal.CustomerPortalApplication"));
    }

    @Test
    void usesDefaultValueForMissingLoggerName() {
        assertEquals("_misc", discriminatingValue(null));
        assertEquals("_misc", discriminatingValue(""));
    }

    @Test
    void siftingAppenderCreatesClassFileInPackageFolder(@TempDir Path dir) throws Exception {
        LoggerContext context = new LoggerContext();
        try {
            context.putProperty("LOG_PATH", dir.toString());
            String configuration = "<configuration>"
                    + "<appender name=\"CLASS_FILE\" class=\"ch.qos.logback.classic.sift.SiftingAppender\">"
                    + "<discriminator class=\"com.cris.customerportal.config.LoggerNameDiscriminator\">"
                    + "<key>loggerPath</key><defaultValue>_misc</defaultValue></discriminator>"
                    + "<sift><appender name=\"FILE-${loggerPath}\" class=\"ch.qos.logback.core.FileAppender\">"
                    + "<file>${LOG_PATH}/${loggerPath}.log</file>"
                    + "<encoder class=\"ch.qos.logback.classic.encoder.PatternLayoutEncoder\">"
                    + "<pattern>%msg%n</pattern></encoder></appender></sift></appender>"
                    + "<root level=\"INFO\"><appender-ref ref=\"CLASS_FILE\"/></root>"
                    + "</configuration>";
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(context);
            configurator.doConfigure(new ByteArrayInputStream(configuration.getBytes(StandardCharsets.UTF_8)));

            Logger logger = context.getLogger("com.cris.customerportal.controller.CustomerController");
            logger.info("class-specific output verified");

            Path classLog = dir.resolve("controller").resolve("CustomerController.log");
            assertTrue(Files.isRegularFile(classLog));
            assertTrue(new String(Files.readAllBytes(classLog), StandardCharsets.UTF_8)
                    .contains("class-specific output verified"));
        } finally {
            context.stop();
        }
    }

    private String discriminatingValue(String loggerName) {
        ILoggingEvent event = mock(ILoggingEvent.class);
        when(event.getLoggerName()).thenReturn(loggerName);
        return discriminator.getDiscriminatingValue(event);
    }
}
