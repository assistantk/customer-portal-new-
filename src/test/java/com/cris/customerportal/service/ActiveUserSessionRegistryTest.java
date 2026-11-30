package com.cris.customerportal.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ActiveUserSessionRegistryTest {

    private ActiveUserSessionRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new ActiveUserSessionRegistry();
    }

    @Test
    void registerAndValidateActiveSession() {
        HttpSession session = mock(HttpSession.class);
        when(session.getId()).thenReturn("sess-1");
        when(session.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE)).thenReturn("tok-1");

        registry.registerSession("user123", "sess-1", "tok-1", session);

        assertTrue(registry.isSessionActive("user123", session));
        // Case insensitive normalization
        assertTrue(registry.isSessionActive("USER123", session));
        assertEquals(1, registry.getActiveSessionCount());
    }

    @Test
    void newLoginFromAnotherDevice_supersedesPreviousSession() {
        HttpSession session1 = mock(HttpSession.class);
        when(session1.getId()).thenReturn("device-A-sess");
        when(session1.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE)).thenReturn("tok-A");

        HttpSession session2 = mock(HttpSession.class);
        when(session2.getId()).thenReturn("device-B-sess");
        when(session2.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE)).thenReturn("tok-B");

        // Device A logs in first
        registry.registerSession("user123", "device-A-sess", "tok-A", session1);
        assertTrue(registry.isSessionActive("user123", session1));

        // Device B logs in second with same user ID
        registry.registerSession("user123", "device-B-sess", "tok-B", session2);

        // Old session on Device A should now be superseded
        assertFalse(registry.isSessionActive("user123", session1));
        verify(session1).invalidate();

        // New session on Device B is the only active session
        assertTrue(registry.isSessionActive("user123", session2));
        assertEquals(1, registry.getActiveSessionCount());
    }

    @Test
    void unregisterRemovesSessionCleanly() {
        HttpSession session = mock(HttpSession.class);
        when(session.getId()).thenReturn("sess-1");
        when(session.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE)).thenReturn("tok-1");

        registry.registerSession("user123", "sess-1", "tok-1", session);
        assertEquals(1, registry.getActiveSessionCount());

        registry.unregisterSession("user123", "sess-1", "tok-1");
        assertEquals(0, registry.getActiveSessionCount());
        assertFalse(registry.isSessionActive("user123", session));
    }

    @Test
    void unregisteringOldSessionDoesNotRemoveNewActiveSession() {
        HttpSession session1 = mock(HttpSession.class);
        when(session1.getId()).thenReturn("sess-1");

        HttpSession session2 = mock(HttpSession.class);
        when(session2.getId()).thenReturn("sess-2");
        when(session2.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE)).thenReturn("tok-2");

        registry.registerSession("user123", "sess-1", "tok-1", session1);
        registry.registerSession("user123", "sess-2", "tok-2", session2);

        // Stale unregister from destroyed sess-1 should not affect sess-2
        registry.unregisterSession("user123", "sess-1", "tok-1");
        assertEquals(1, registry.getActiveSessionCount());
        assertTrue(registry.isSessionActive("user123", session2));
    }

    @Test
    void simultaneousLoginsLeaveOnlyOneActiveSession() throws Exception {
        HttpSession session1 = mock(HttpSession.class);
        when(session1.getId()).thenReturn("concurrent-sess-1");
        when(session1.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE)).thenReturn("tok-1");

        HttpSession session2 = mock(HttpSession.class);
        when(session2.getId()).thenReturn("concurrent-sess-2");
        when(session2.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE)).thenReturn("tok-2");

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = executor.submit(() -> {
                await(start);
                registry.registerSession("user123", "concurrent-sess-1", "tok-1", session1);
            });
            Future<?> second = executor.submit(() -> {
                await(start);
                registry.registerSession("user123", "concurrent-sess-2", "tok-2", session2);
            });
            start.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);

            assertNotEquals(
                    registry.isSessionActive("user123", session1),
                    registry.isSessionActive("user123", session2));
            assertEquals(1, registry.getActiveSessionCount());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void sharedRegistryUsesDatabaseAsTheAuthoritativeSessionMapping() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenReturn(1);
        ActiveUserSessionRegistry sharedRegistry = new ActiveUserSessionRegistry(jdbcTemplate);
        HttpSession session = mock(HttpSession.class);
        when(session.getId()).thenReturn("shared-session");
        when(session.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE)).thenReturn("shared-token");

        Map<String, Object> activeRow = new HashMap<>();
        activeRow.put("SESSION_ID", "shared-session");
        activeRow.put("SESSION_TOKEN", "shared-token");
        when(jdbcTemplate.queryForList(contains("SELECT SESSION_ID"), eq("USER123")))
                .thenReturn(Collections.singletonList(activeRow), Collections.singletonList(activeRow));

        sharedRegistry.registerSession("user123", "shared-session", "shared-token", session);
        assertTrue(sharedRegistry.isSessionActive("USER123", session));
        when(jdbcTemplate.queryForList(contains("SELECT SESSION_ID"), eq("USER123")))
                .thenReturn(Collections.emptyList());
        assertFalse(sharedRegistry.isSessionActive("USER123", session));
        sharedRegistry.unregisterSessionById("shared-session");
        verify(jdbcTemplate).update(
                contains("MERGE INTO FCG_ACTIVE_SESSIONS"),
                eq("USER123"), eq("shared-session"), eq("shared-token"));
        verify(jdbcTemplate).update(
                contains("DELETE FROM FCG_ACTIVE_SESSIONS WHERE SESSION_ID = ?"),
                eq("shared-session"));
        verify(jdbcTemplate, times(3)).queryForList(contains("SELECT SESSION_ID"), eq("USER123"));
    }

    @Test
    void nullAndEmptyInputsHandledSafely() {
        assertFalse(registry.isSessionActive(null, null));
        assertFalse(registry.isSessionActive("user", null));
        assertNull(registry.registerSession(null, "s1", "t1", null));
        assertNull(registry.registerSession("  ", "s1", "t1", null));
        assertNull(registry.registerSession("user", null, "t1", null));
    }

    private void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError(exception);
        }
    }
}
