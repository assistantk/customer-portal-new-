package com.cris.customerportal.config;

import com.cris.customerportal.service.ActiveUserSessionRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.servlet.http.HttpSession;
import javax.servlet.http.HttpSessionEvent;
import javax.servlet.http.HttpSessionListener;

/**
 * Standard Servlet HttpSessionListener that ensures whenever an HTTP session is destroyed
 * (inactivity timeout, WebLogic session expiry, or explicit invalidation), its record is
 * cleanly unregistered from {@link ActiveUserSessionRegistry}.
 */
@Component
public class SessionCleanupListener implements HttpSessionListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(SessionCleanupListener.class);

    private final ActiveUserSessionRegistry sessionRegistry;

    @Autowired
    public SessionCleanupListener(ActiveUserSessionRegistry sessionRegistry) {
        this.sessionRegistry = sessionRegistry;
    }

    @Override
    public void sessionCreated(HttpSessionEvent se) {
        LOGGER.debug("HttpSession created");
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent se) {
        HttpSession session = se.getSession();
        String sessionId = session.getId();
        LOGGER.debug("HttpSession destroyed");

        if (sessionRegistry != null) {
            LOGGER.info("Cleaning up active session on session destruction");
            sessionRegistry.unregisterSessionById(sessionId);
        }
    }
}
