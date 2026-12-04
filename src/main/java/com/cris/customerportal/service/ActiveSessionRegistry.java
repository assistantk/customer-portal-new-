package com.cris.customerportal.service;

import org.springframework.stereotype.Component;

import javax.servlet.http.HttpSession;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Remembers the latest login of every user so that only one web session per User ID stays valid.
 *
 * Each successful login stores a new random token in its HTTP session and in this registry.
 * An older session still holds the previous token, so it is treated as superseded.
 *
 * Kept in memory: works for a single application server instance.
 */
@Component
public class ActiveSessionRegistry {

    private static final String TOKEN_KEY = "LOGIN_TOKEN";
    private static final String USER_KEY = "LOGIN_TOKEN_USER";

    private final ConcurrentMap<String, String> latestTokenByUser = new ConcurrentHashMap<>();

    /** Call after a successful login. Any earlier session of this user becomes superseded. */
    public void register(String userId, HttpSession session) {
        if (userId == null || userId.trim().isEmpty() || session == null) {
            return;
        }
        String userKey = userId.trim().toUpperCase(Locale.ROOT);
        String token = UUID.randomUUID().toString();
        session.setAttribute(USER_KEY, userKey);
        session.setAttribute(TOKEN_KEY, token);
        latestTokenByUser.put(userKey, token);
    }

    /** True when the same user has logged in again after this session was created. */
    public boolean isSuperseded(HttpSession session) {
        if (session == null) {
            return false;
        }
        Object userKey = session.getAttribute(USER_KEY);
        Object token = session.getAttribute(TOKEN_KEY);
        if (!(userKey instanceof String) || !(token instanceof String)) {
            return false;
        }
        String latest = latestTokenByUser.get(userKey);
        return latest != null && !latest.equals(token);
    }
}
