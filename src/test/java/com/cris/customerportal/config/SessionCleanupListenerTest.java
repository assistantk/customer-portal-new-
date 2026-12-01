package com.cris.customerportal.config;

import com.cris.customerportal.service.ActiveUserSessionRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.web.context.WebApplicationContext;

import javax.servlet.ServletContext;
import javax.servlet.http.HttpSession;
import javax.servlet.http.HttpSessionEvent;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class SessionCleanupListenerTest {

    @Test
    void sessionDestroyedUnregistersOnlyTheDestroyedSession() {
        ActiveUserSessionRegistry sessionRegistry = new ActiveUserSessionRegistry();
        HttpSession destroyedSession = mock(HttpSession.class);
        HttpSession survivingSession = mock(HttpSession.class);
        when(destroyedSession.getId()).thenReturn("destroyed-session");
        when(destroyedSession.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE))
                .thenReturn("destroyed-token");
        when(survivingSession.getId()).thenReturn("surviving-session");
        when(survivingSession.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE))
                .thenReturn("surviving-token");
        sessionRegistry.registerSession("user-1", "destroyed-session", "destroyed-token", destroyedSession);
        sessionRegistry.registerSession("user-2", "surviving-session", "surviving-token", survivingSession);

        ServletContext servletContext = mock(ServletContext.class);
        WebApplicationContext applicationContext = mock(WebApplicationContext.class);
        when(destroyedSession.getServletContext()).thenReturn(servletContext);
        when(servletContext.getAttribute(WebApplicationContext.ROOT_WEB_APPLICATION_CONTEXT_ATTRIBUTE))
                .thenReturn(applicationContext);
        when(applicationContext.getBean(ActiveUserSessionRegistry.class)).thenReturn(sessionRegistry);

        new SessionCleanupListener().sessionDestroyed(new HttpSessionEvent(destroyedSession));

        assertFalse(sessionRegistry.isSessionActive("user-1", destroyedSession));
        assertTrue(sessionRegistry.isSessionActive("user-2", survivingSession));
    }

    @Test
    void sessionDestroyedIsSafeWhenApplicationContextIsUnavailable() {
        HttpSession session = mock(HttpSession.class);
        when(session.getId()).thenReturn("session-id");
        when(session.getServletContext()).thenReturn(mock(ServletContext.class));

        new SessionCleanupListener().sessionDestroyed(new HttpSessionEvent(session));
    }
}
