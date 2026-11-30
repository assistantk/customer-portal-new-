package com.cris.customerportal.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.servlet.http.HttpSession;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Server-side registry that maps each normalized user ID to its single active application session.
 *
 * <p>The shared database row is authoritative across WebLogic JVMs. The local map only keeps
 * session handles so sessions on this JVM can also be explicitly invalidated.
 *
 * <p>Requirements:
 * <ul>
 *   <li>Only one active session per user ID across devices, browsers, and cluster nodes.</li>
 *   <li>When a user completes a new login, any previous active session is immediately superseded
 *       and invalidated.</li>
 *   <li>Protected requests from superseded sessions are rejected with HTTP 401 SESSION_SUPERSEDED.</li>
 *   <li>Session cleanup occurs automatically on logout, inactivity timeout, or session destruction.</li>
 *   <li>Thread-safe and atomic session replacement using {@link ConcurrentHashMap#compute}.</li>
 * </ul>
 */
@Component
public class ActiveUserSessionRegistry {

    private static final Logger LOGGER = LoggerFactory.getLogger(ActiveUserSessionRegistry.class);

    public static final String SESSION_USER_ATTRIBUTE = "ACTIVE_SESSION_USER_ID";
    public static final String SESSION_TOKEN_ATTRIBUTE = "ACTIVE_SESSION_TOKEN";

    private static final String SESSION_TABLE = "FCG_ACTIVE_SESSIONS";
    private static final String UPSERT_SESSION_SQL =
            "MERGE INTO " + SESSION_TABLE + " target " +
            "USING (SELECT ? USER_ID, ? SESSION_ID, ? SESSION_TOKEN FROM DUAL) src " +
            "ON (target.USER_ID = src.USER_ID) " +
            "WHEN MATCHED THEN UPDATE SET target.SESSION_ID = src.SESSION_ID, " +
            "target.SESSION_TOKEN = src.SESSION_TOKEN, target.UPDATED_AT = SYSTIMESTAMP " +
            "WHEN NOT MATCHED THEN INSERT (USER_ID, SESSION_ID, SESSION_TOKEN, UPDATED_AT) " +
            "VALUES (src.USER_ID, src.SESSION_ID, src.SESSION_TOKEN, SYSTIMESTAMP)";

    private final JdbcTemplate jdbcTemplate;

    public ActiveUserSessionRegistry() {
        this.jdbcTemplate = null;
    }

    @Autowired
    public ActiveUserSessionRegistry(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Internal record holding active session state for a single user.
     */
    public static final class ActiveSessionRecord {
        private final String sessionId;
        private final String sessionToken;
        private final WeakReference<HttpSession> sessionRef;
        private final long creationTimeMillis;

        public ActiveSessionRecord(String sessionId, String sessionToken, HttpSession session) {
            this.sessionId = sessionId;
            this.sessionToken = sessionToken;
            this.sessionRef = session != null ? new WeakReference<>(session) : null;
            this.creationTimeMillis = System.currentTimeMillis();
        }

        public String getSessionId() {
            return sessionId;
        }

        public String getSessionToken() {
            return sessionToken;
        }

        public HttpSession getHttpSession() {
            return sessionRef != null ? sessionRef.get() : null;
        }

        public long getCreationTimeMillis() {
            return creationTimeMillis;
        }
    }

    private final ConcurrentHashMap<String, ActiveSessionRecord> activeSessions = new ConcurrentHashMap<>();

    /**
     * Atomically registers a newly authenticated session for the given user, invalidating any
     * previously active session for that user.
     *
     * @param rawUserId the user ID to associate
     * @param sessionId the HTTP session ID
     * @param sessionToken a unique cryptographic token stored in the session
     * @param session the HTTP session reference
     * @return the new ActiveSessionRecord
     */
    public ActiveSessionRecord registerSession(String rawUserId, String sessionId, String sessionToken,
                                              HttpSession session) {
        if (rawUserId == null || rawUserId.trim().isEmpty()
                || sessionId == null || sessionId.trim().isEmpty()
                || sessionToken == null || sessionToken.trim().isEmpty() || session == null) {
            return null;
        }
        String normalizedUserId = normalize(rawUserId);

        if (jdbcTemplate != null) {
            registerSharedSession(normalizedUserId, sessionId, sessionToken);
        }

        ActiveSessionRecord replacement = new ActiveSessionRecord(sessionId, sessionToken, session);
        AtomicReference<ActiveSessionRecord> previous = new AtomicReference<>();
        activeSessions.compute(normalizedUserId, (key, existing) -> {
            previous.set(existing);
            return replacement;
        });

        ActiveSessionRecord existing = previous.get();
        if (jdbcTemplate != null
                && !isSharedSessionCurrent(normalizedUserId, sessionId, sessionToken)) {
            if (existing == null) {
                activeSessions.remove(normalizedUserId, replacement);
            } else {
                activeSessions.replace(normalizedUserId, replacement, existing);
            }
            return replacement;
        }
        if (existing != null && !existing.getSessionId().equals(sessionId)) {
            LOGGER.info("Superseding prior active session for user {}", normalizedUserId);
            HttpSession oldSession = existing.getHttpSession();
            if (oldSession != null) {
                try {
                    oldSession.invalidate();
                    LOGGER.info("Prior HttpSession invalidated successfully for user {}", normalizedUserId);
                } catch (IllegalStateException e) {
                    LOGGER.debug("Prior HttpSession was already invalidated for user {}", normalizedUserId);
                }
            }
        }
        return replacement;
    }

    /**
     * Checks if the supplied session is the single currently active session for the user.
     *
     * @param rawUserId the user ID
     * @param session the HTTP session being inspected
     * @return true if this session is the active registered session; false otherwise
     */
    public boolean isSessionActive(String rawUserId, HttpSession session) {
        if (rawUserId == null || session == null) {
            return false;
        }
        String normalizedUserId = normalize(rawUserId);
        String activeSessionId;
        String activeSessionToken;
        if (jdbcTemplate != null) {
            Map<String, Object> activeRow = findSharedSession(normalizedUserId);
            if (activeRow == null) {
                LOGGER.debug("No active session record found in shared registry for user {}", normalizedUserId);
                return false;
            }
            activeSessionId = activeRow.get("SESSION_ID").toString();
            activeSessionToken = activeRow.get("SESSION_TOKEN").toString();
        } else {
            ActiveSessionRecord record = activeSessions.get(normalizedUserId);
            if (record == null) {
                LOGGER.debug("No active session record found in registry for user {}", normalizedUserId);
                return false;
            }
            activeSessionId = record.getSessionId();
            activeSessionToken = record.getSessionToken();
        }

        String presentedSessionId;
        Object sessionTokenObj = null;
        try {
            presentedSessionId = session.getId();
            sessionTokenObj = session.getAttribute(SESSION_TOKEN_ATTRIBUTE);
        } catch (IllegalStateException e) {
            return false;
        }

        boolean idMatches = activeSessionId.equals(presentedSessionId);
        boolean tokenMatches = sessionTokenObj != null && activeSessionToken.equals(sessionTokenObj.toString());

        if (idMatches && tokenMatches) {
            return true;
        }

        LOGGER.warn("Session check failed for user {}: session ID match={}, session token match={}",
                normalizedUserId, idMatches, tokenMatches);
        return false;
    }

    /**
     * Unregisters an active session if it matches the current session ID and token.
     *
     * @param rawUserId the user ID
     * @param sessionId the session ID being removed
     * @param sessionToken the session token being removed
     */
    public void unregisterSession(String rawUserId, String sessionId, String sessionToken) {
        if (rawUserId == null || sessionId == null) {
            return;
        }
        String normalizedUserId = normalize(rawUserId);
        if (jdbcTemplate != null) {
            if (sessionToken == null) {
                jdbcTemplate.update(
                        "DELETE FROM " + SESSION_TABLE + " WHERE USER_ID = ? AND SESSION_ID = ?",
                        normalizedUserId, sessionId);
            } else {
                jdbcTemplate.update(
                        "DELETE FROM " + SESSION_TABLE + " WHERE USER_ID = ? AND SESSION_ID = ? AND SESSION_TOKEN = ?",
                        normalizedUserId, sessionId, sessionToken);
            }
        }
        activeSessions.computeIfPresent(normalizedUserId, (key, existing) -> {
            boolean matchesId = existing.getSessionId().equals(sessionId);
            boolean matchesToken = sessionToken == null || existing.getSessionToken().equals(sessionToken);
            if (matchesId && matchesToken) {
                LOGGER.info("Unregistering active session for user {}", normalizedUserId);
                return null;
            }
            return existing;
        });
    }

    public void unregisterSessionById(String sessionId) {
        if (sessionId == null) {
            return;
        }
        if (jdbcTemplate != null) {
            jdbcTemplate.update(
                    "DELETE FROM " + SESSION_TABLE + " WHERE SESSION_ID = ?",
                    sessionId);
        }
        activeSessions.entrySet().removeIf(entry ->
                entry.getValue().getSessionId().equals(sessionId));
    }

    /**
     * Returns the number of currently active registered users.
     */
    public int getActiveSessionCount() {
        if (jdbcTemplate != null) {
            Integer count = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM " + SESSION_TABLE, Integer.class);
            return count != null ? count : 0;
        }
        return activeSessions.size();
    }

    /**
     * Clears all registrations (primarily for unit tests).
     */
    public void clear() {
        activeSessions.clear();
    }

    private static String normalize(String userId) {
        return userId.trim().toUpperCase(Locale.ROOT);
    }

    private void registerSharedSession(String normalizedUserId, String sessionId, String sessionToken) {
        try {
            jdbcTemplate.update(UPSERT_SESSION_SQL, normalizedUserId, sessionId, sessionToken);
        } catch (DuplicateKeyException exception) {
            int updated = jdbcTemplate.update(
                    "UPDATE " + SESSION_TABLE
                            + " SET SESSION_ID = ?, SESSION_TOKEN = ?, UPDATED_AT = SYSTIMESTAMP WHERE USER_ID = ?",
                    sessionId, sessionToken, normalizedUserId);
            if (updated == 0) {
                throw exception;
            }
        }
    }

    private boolean isSharedSessionCurrent(String normalizedUserId, String sessionId, String sessionToken) {
        Map<String, Object> activeRow = findSharedSession(normalizedUserId);
        return activeRow != null
                && sessionId.equals(activeRow.get("SESSION_ID"))
                && sessionToken.equals(activeRow.get("SESSION_TOKEN"));
    }

    private Map<String, Object> findSharedSession(String normalizedUserId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT SESSION_ID, SESSION_TOKEN FROM " + SESSION_TABLE + " WHERE USER_ID = ?",
                normalizedUserId);
        return rows.isEmpty() ? null : rows.get(0);
    }
}
