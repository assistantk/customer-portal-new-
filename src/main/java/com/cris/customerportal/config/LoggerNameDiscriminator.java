package com.cris.customerportal.config;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.sift.AbstractDiscriminator;

/**
 * Turns the logger name into a folder path (base package removed).
 * com.cris.customerportal.controller.AuthController      -> controller/AuthController
 * com.cris.customerportal.service.CustomerServiceImpl    -> service/CustomerServiceImpl
 * com.cris.customerportal.repository.CustomerRepository  -> repository/CustomerRepository
 * com.cris.customerportal.CustomerPortalApplication      -> CustomerPortalApplication
 *
 * The server-wise folder is handled by LOG_PATH in logback-spring.xml.
 */
public class LoggerNameDiscriminator extends AbstractDiscriminator<ILoggingEvent> {

    private static final String BASE_PACKAGE = "com.cris.customerportal.";

    private String key = "loggerPath";
    private String defaultValue = "_misc";

    @Override
    public String getDiscriminatingValue(ILoggingEvent event) {
        String name = event.getLoggerName();
        if (name == null || name.isEmpty()) {
            return defaultValue;
        }
        if (name.startsWith(BASE_PACKAGE)) {
            name = name.substring(BASE_PACKAGE.length());
        }
        // safe characters only, dots -> folders
        return name.replaceAll("[^A-Za-z0-9._$]", "_")
                   .replace('.', '/');
    }

    @Override
    public String getKey() { return key; }
    public void setKey(String key) { this.key = key; }

    public String getDefaultValue() { return defaultValue; }
    public void setDefaultValue(String defaultValue) { this.defaultValue = defaultValue; }
}
