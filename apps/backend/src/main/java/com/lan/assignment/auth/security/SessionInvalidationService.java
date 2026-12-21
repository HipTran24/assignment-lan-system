package com.lan.assignment.auth.security;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionIdListener;
import jakarta.servlet.http.HttpSessionListener;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Quan ly cac HttpSession dang hoat dong theo userId de huy phien tuc thi
 * khi tai khoan bi khoa, reset mat khau, hoac nguoi dung doi mat khau.
 */
@Component
public class SessionInvalidationService implements HttpSessionListener, HttpSessionIdListener {

    public static final String SESSION_USER_ID_ATTR = "LANSUBMIT_USER_ID";

    private final ConcurrentHashMap<Long, ConcurrentHashMap<String, HttpSession>> activeSessionsByUser =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Long> userIdBySessionId = new ConcurrentHashMap<>();

    public void registerSession(Long userId, HttpSession session) {
        if (userId == null || session == null) {
            return;
        }
        String sessionId = session.getId();
        Long previousOwner = userIdBySessionId.put(sessionId, userId);
        if (previousOwner != null && !previousOwner.equals(userId)) {
            removeFromUserMap(previousOwner, sessionId);
        }
        session.setAttribute(SESSION_USER_ID_ATTR, userId);
        activeSessionsByUser
                .computeIfAbsent(userId, k -> new ConcurrentHashMap<>())
                .put(sessionId, session);
    }

    public void unregisterSession(HttpSession session) {
        if (session != null) {
            unregisterSession(session.getId());
        }
    }

    public void unregisterSession(String sessionId) {
        if (sessionId == null) {
            return;
        }
        Long userId = userIdBySessionId.remove(sessionId);
        if (userId != null) {
            removeFromUserMap(userId, sessionId);
        }
    }

    /**
     * Huy toan bo HttpSession cua userId, ngoai tru exceptSessionId (neu khac null).
     *
     * @return so phien da bi huy
     */
    public int invalidateUserSessions(Long userId, String exceptSessionId) {
        if (userId == null) {
            return 0;
        }
        ConcurrentHashMap<String, HttpSession> sessions = activeSessionsByUser.get(userId);
        if (sessions == null || sessions.isEmpty()) {
            return 0;
        }

        List<Map.Entry<String, HttpSession>> toInvalidate = new ArrayList<>();
        for (Map.Entry<String, HttpSession> entry : sessions.entrySet()) {
            if (exceptSessionId == null || !exceptSessionId.equals(entry.getKey())) {
                toInvalidate.add(entry);
            }
        }

        int invalidatedCount = 0;
        for (Map.Entry<String, HttpSession> entry : toInvalidate) {
            String sid = entry.getKey();
            HttpSession session = sessions.remove(sid);
            userIdBySessionId.remove(sid, userId);
            if (session != null) {
                try {
                    session.invalidate();
                    invalidatedCount++;
                } catch (IllegalStateException ignored) {
                    // Phien da bi huy truoc do
                }
            }
        }

        activeSessionsByUser.computeIfPresent(userId, (k, map) -> map.isEmpty() ? null : map);
        return invalidatedCount;
    }

    /**
     * Huy toan bo HttpSession hien hanh cua userId (dung khi ADMIN khoa tai khoan hoac reset mat khau).
     */
    public int invalidateAllUserSessions(Long userId) {
        return invalidateUserSessions(userId, null);
    }

    public int getActiveSessionCount(Long userId) {
        if (userId == null) {
            return 0;
        }
        ConcurrentHashMap<String, HttpSession> sessions = activeSessionsByUser.get(userId);
        return sessions != null ? sessions.size() : 0;
    }

    @Override
    public void sessionDestroyed(HttpSessionEvent se) {
        HttpSession session = se.getSession();
        if (session != null) {
            unregisterSession(session.getId());
        }
    }

    @Override
    public void sessionIdChanged(HttpSessionEvent event, String oldSessionId) {
        HttpSession session = event.getSession();
        if (session == null || oldSessionId == null) {
            return;
        }
        String newSessionId = session.getId();
        Long userId = userIdBySessionId.remove(oldSessionId);
        if (userId != null) {
            userIdBySessionId.put(newSessionId, userId);
            ConcurrentHashMap<String, HttpSession> sessions = activeSessionsByUser.get(userId);
            if (sessions != null) {
                sessions.remove(oldSessionId);
                sessions.put(newSessionId, session);
            }
        }
    }

    private void removeFromUserMap(Long userId, String sessionId) {
        activeSessionsByUser.computeIfPresent(userId, (k, map) -> {
            map.remove(sessionId);
            return map.isEmpty() ? null : map;
        });
    }
}
