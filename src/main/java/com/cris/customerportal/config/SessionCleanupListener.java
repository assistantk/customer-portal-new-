package com.cris.customerportal.config;

import com.cris.customerportal.service.ActiveUserSessionRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.dao.DataAccessException;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

import javax.servlet.ServletContext;
import javax.servlet.http.HttpSession;
import javax.servlet.http.HttpSessionEvent;
import javax.servlet.http.HttpSessionListener;

/**
 * Standard Servlet HttpSessionListener that unregisters destroyed sessions from
 * {@link ActiveUserSessionRegistry}.
 */
public class SessionCleanupListener implements HttpSessionListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(SessionCleanupListener.class);

    public SessionCleanupListener() {
    }

    @Override
    public void sessionCreated(HttpSessionEvent se) {
        LOGGER.debug("HttpSession created");
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent se) {
        if (se == null || se.getSession() == null) {
            LOGGER.debug("Ignoring session destruction event without a session");
            return;
        }

        HttpSession session = se.getSession();
        final String sessionId;
        final ServletContext servletContext;
        try {
            sessionId = session.getId();
            servletContext = session.getServletContext();
        } catch (IllegalStateException exception) {
            LOGGER.debug("Ignoring session destruction event without accessible session information", exception);
            return;
        }

        final ActiveUserSessionRegistry sessionRegistry;
        try {
            WebApplicationContext applicationContext =
                    WebApplicationContextUtils.getWebApplicationContext(servletContext);
            if (applicationContext == null) {
                LOGGER.debug("Skipping session registry cleanup because the application context is unavailable");
                return;
            }
            sessionRegistry = applicationContext.getBean(ActiveUserSessionRegistry.class);
        } catch (IllegalStateException exception) {
            LOGGER.debug("Skipping session registry cleanup because the application context is shutting down", exception);
            return;
        } catch (BeansException exception) {
            LOGGER.error("Unable to resolve the active session registry during session cleanup", exception);
            return;
        }

        try {
            LOGGER.info("Cleaning up active session on session destruction");
            sessionRegistry.unregisterSessionById(sessionId);
        } catch (DataAccessException exception) {
            LOGGER.error("Unable to remove the destroyed session from the active session registry", exception);
        }
    }
}
