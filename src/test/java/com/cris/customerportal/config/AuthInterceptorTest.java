package com.cris.customerportal.config;

import com.cris.customerportal.controller.AuthController;
import com.cris.customerportal.dto.AuthUserDto;
import com.cris.customerportal.service.ActiveUserSessionRegistry;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthInterceptorTest {

    private AuthInterceptor interceptor;
    private HttpServletRequest request;
    private HttpServletResponse response;
    private HttpSession session;
    private StringWriter responseWriter;
    private ActiveUserSessionRegistry registry;

    @BeforeEach
    void setUp() throws Exception {
        registry = mock(ActiveUserSessionRegistry.class);
        when(registry.isSessionActive(anyString(), any(HttpSession.class))).thenReturn(true);
        interceptor = new AuthInterceptor(registry);
        request = mock(HttpServletRequest.class);
        response = mock(HttpServletResponse.class);
        session = mock(HttpSession.class);
        responseWriter = new StringWriter();

        when(response.getWriter()).thenReturn(new PrintWriter(responseWriter));
        when(request.getMethod()).thenReturn("GET");
    }

    @Test
    void optionsRequest_isAlwaysAllowedForCors() throws Exception {
        when(request.getMethod()).thenReturn("OPTIONS");

        assertTrue(interceptor.preHandle(request, response, new Object()));
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void unauthenticatedRequest_isRejectedWith401() throws Exception {
        when(request.getSession(false)).thenReturn(null);
        when(request.getRequestURI()).thenReturn("/api/customers/lookup");

        assertFalse(interceptor.preHandle(request, response, new Object()));
        verify(response).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        assertTrue(responseWriter.toString().contains("Authentication required"));
    }

    @Test
    void authenticatedUser_withoutSrDcmDesignation_isRejectedFromCodeGenerationApi() throws Exception {
        AuthUserDto user = new AuthUserDto("USR1", "Standard User", "USER", "Y");
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(AuthController.AUTH_SESSION_KEY)).thenReturn(user);
        when(request.getRequestURI()).thenReturn("/api/customers/lookup");

        assertFalse(interceptor.preHandle(request, response, new Object()));
        verify(response).setStatus(HttpServletResponse.SC_FORBIDDEN);
        assertTrue(responseWriter.toString().contains(
                "This page is available only to users with the SR-DCM role."));
    }

    @Test
    void authenticatedSrDcmUser_accessCodeGenerationAndVerificationApis_isAllowed() throws Exception {
        AuthUserDto user = new AuthUserDto("USR1", "Senior DCM", "SR-DCM", "Y");
        user.setDesignation(" sr-dcm ");
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(AuthController.AUTH_SESSION_KEY)).thenReturn(user);
        when(request.getRequestURI()).thenReturn("/api/customers/new-generate-code");

        assertTrue(interceptor.preHandle(request, response, new Object()));
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void secondLoginRevokesThePreviousSessionOnProtectedApis() throws Exception {
        AuthUserDto user = new AuthUserDto("USR1", "Senior DCM", "SR-DCM", "Y");
        user.setDesignation("SR-DCM");
        HttpSession secondSession = mock(HttpSession.class);
        HttpServletRequest secondRequest = mock(HttpServletRequest.class);
        when(session.getId()).thenReturn("device-a-session");
        when(session.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE)).thenReturn("token-a");
        when(secondSession.getId()).thenReturn("device-b-session");
        when(secondSession.getAttribute(ActiveUserSessionRegistry.SESSION_TOKEN_ATTRIBUTE)).thenReturn("token-b");
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(AuthController.AUTH_SESSION_KEY)).thenReturn(user);
        when(request.getRequestURI()).thenReturn("/api/customers/lookup");
        when(secondRequest.getMethod()).thenReturn("GET");
        when(secondRequest.getSession(false)).thenReturn(secondSession);
        when(secondSession.getAttribute(AuthController.AUTH_SESSION_KEY)).thenReturn(user);
        when(secondRequest.getRequestURI()).thenReturn("/api/customers/lookup");
        ActiveUserSessionRegistry singleSessionRegistry = new ActiveUserSessionRegistry();
        singleSessionRegistry.registerSession("USR1", "device-a-session", "token-a", session);
        singleSessionRegistry.registerSession("USR1", "device-b-session", "token-b", secondSession);
        AuthInterceptor enforcingInterceptor = new AuthInterceptor(singleSessionRegistry);

        assertFalse(enforcingInterceptor.preHandle(request, response, new Object()));
        assertTrue(enforcingInterceptor.preHandle(secondRequest, response, new Object()));
        verify(session, atLeastOnce()).invalidate();
        verify(secondSession, never()).invalidate();
    }

    @Test
    void nonAdminUser_attemptAdminOperation_isRejectedWith403() throws Exception {
        AuthUserDto normalUser = new AuthUserDto("USR1", "Standard User", "USER", "Y");
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(AuthController.AUTH_SESSION_KEY)).thenReturn(normalUser);
        when(request.getRequestURI()).thenReturn("/api/customers/global-delete");
        when(request.getMethod()).thenReturn("DELETE");

        assertFalse(interceptor.preHandle(request, response, new Object()));
        verify(response).setStatus(HttpServletResponse.SC_FORBIDDEN);
        assertTrue(responseWriter.toString().contains("Administrator privileges required"));
    }

    @Test
    void adminUser_attemptAdminOperation_isAllowed() throws Exception {
        AuthUserDto adminUser = new AuthUserDto("ADMIN1", "Admin User", "ADMIN", "Y");
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(AuthController.AUTH_SESSION_KEY)).thenReturn(adminUser);
        when(request.getRequestURI()).thenReturn("/api/customers/global-delete");
        when(request.getMethod()).thenReturn("DELETE");

        assertTrue(interceptor.preHandle(request, response, new Object()));
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void roleFieldCannotOverrideTheSelectedSessionDesignation() throws Exception {
        AuthUserDto user = new AuthUserDto("USR1", "Senior DCM", "SR-DCM", "Y");
        user.setDesignation("DCM");
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(AuthController.AUTH_SESSION_KEY)).thenReturn(user);
        when(request.getRequestURI()).thenReturn("/api/customers/ownership-submit");

        assertFalse(interceptor.preHandle(request, response, new Object()));
        verify(response).setStatus(HttpServletResponse.SC_FORBIDDEN);
    }

    @Test
    void authenticatedNonAdminUser_canSubmitDbaDeleteRequest() throws Exception {
        AuthUserDto normalUser = new AuthUserDto("USR1", "Standard User", "USER", "Y");
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(AuthController.AUTH_SESSION_KEY)).thenReturn(normalUser);
        when(request.getRequestURI()).thenReturn("/api/customers/delete-requests/submit");
        when(request.getMethod()).thenReturn("POST");

        assertTrue(interceptor.preHandle(request, response, new Object()));
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void authenticatedNonAdminUser_canVerifyDbaDeleteRequest() throws Exception {
        AuthUserDto normalUser = new AuthUserDto("USR1", "Standard User", "USER", "Y");
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(AuthController.AUTH_SESSION_KEY)).thenReturn(normalUser);
        when(request.getRequestURI()).thenReturn("/api/customers/delete-requests/verify");
        when(request.getMethod()).thenReturn("POST");

        assertTrue(interceptor.preHandle(request, response, new Object()));
        verify(response, never()).setStatus(anyInt());
    }

    @Test
    void unauthenticatedDeleteRequest_isStillRejectedWith401() throws Exception {
        when(request.getSession(false)).thenReturn(null);
        when(request.getRequestURI()).thenReturn("/api/customers/delete-requests/verify");
        when(request.getMethod()).thenReturn("POST");

        assertFalse(interceptor.preHandle(request, response, new Object()));
        verify(response).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        assertTrue(responseWriter.toString().contains("Authentication required"));
    }

    @Test
    void supersededSession_isRejectedWith401SessionSuperseded() throws Exception {
        com.cris.customerportal.service.ActiveUserSessionRegistry mockRegistry =
                mock(com.cris.customerportal.service.ActiveUserSessionRegistry.class);
        AuthInterceptor interceptorWithRegistry = new AuthInterceptor(mockRegistry);

        AuthUserDto user = new AuthUserDto("USR1", "Standard User", "USER", "Y");
        user.setDesignation("SR-DCM");
        when(request.getSession(false)).thenReturn(session);
        when(session.getAttribute(AuthController.AUTH_SESSION_KEY)).thenReturn(user);
        when(request.getRequestURI()).thenReturn("/api/customers/lookup");
        when(mockRegistry.isSessionActive(eq("USR1"), eq(session))).thenReturn(false);

        assertFalse(interceptorWithRegistry.preHandle(request, response, new Object()));
        verify(response).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        verify(session).invalidate();
        assertTrue(responseWriter.toString().contains("SESSION_SUPERSEDED"));
        assertTrue(responseWriter.toString().contains("another device"));
    }
}
