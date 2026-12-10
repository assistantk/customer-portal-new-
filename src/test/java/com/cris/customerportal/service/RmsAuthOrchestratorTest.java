package com.cris.customerportal.service;

import com.cris.customerportal.dto.AuthUserDto;
import com.cris.customerportal.dto.RmsApiResponse;
import com.cris.customerportal.dto.RmsLoginRequest;
import com.cris.customerportal.dto.RmsOtpGenerateRequest;
import com.cris.customerportal.dto.RmsOtpVerifyRequest;
import com.cris.customerportal.dto.RmsSessionMaintenanceRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentCaptor.forClass;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RmsAuthOrchestratorTest {

    private static final String TEST_CLIENT_ID = "192.168.1.100";
    private static final String HTTP_SESSION_ID = "http-session-test-1";

    private RmsAuthOrchestrator orchestrator;
    private RmsApiClient mockClient;

    @Test
    void rmsApiBaseUrlAllowsHttpAndRejectsEmbeddedCredentials() {
        assertDoesNotThrow(() ->
                RmsApiClient.requireApiBaseUrl("http://10.60.201.192:7101/RMS"));
        assertDoesNotThrow(() ->
                RmsApiClient.requireApiBaseUrl("https://rms.example.org/RMS"));
        assertThrows(IllegalStateException.class, () ->
                RmsApiClient.requireApiBaseUrl("http://user@rms.example.org/RMS"));
    }

    @Test
    void rmsApiBaseUrlTrimsSurroundingWhitespaceAndTrailingSlashes() {
        assertEquals("http://10.60.201.192:7101/RMS",
                RmsApiClient.normalizeApiBaseUrl("  http://10.60.201.192:7101/RMS/   "));
        assertThrows(IllegalStateException.class, () ->
                RmsApiClient.normalizeApiBaseUrl("http://rms.example.org/RMS path"));
    }

    private static void stubSessionTermination(RmsApiClient client) {
        RmsApiResponse ok = new RmsApiResponse();
        ok.setErrorNo("");
        when(client.terminateAllSessions(any(RmsSessionMaintenanceRequest.class))).thenReturn(ok);
    }

    @Test
    void loginRunsBeforeLogoutAllAndLogoutFailureStillCallsLogin() {
        RmsApiClient client = mock(RmsApiClient.class);
        RmsApiResponse accepted = new RmsApiResponse();
        accepted.setErrorNo("0");
        accepted.setUserId("SREEJU");
        accepted.setSrvcName("ATVLDTUSER");
        accepted.setRoleId("SR-DCM");
        when(client.validateUser(any(RmsLoginRequest.class))).thenReturn(accepted);
        RmsApiResponse failed = new RmsApiResponse();
        failed.setStatus("E");
        failed.setErrorNo("99");
        when(client.terminateAllSessions(any(RmsSessionMaintenanceRequest.class))).thenReturn(failed);
        RmsAuthOrchestrator o = new RmsAuthOrchestrator(client, "FreightCodeGenerator", "1.1.1.1");
        assertThrows(RmsApiException.class,
                () -> o.validateCredentials("SREEJU", "x", "TKD", "10.0.0.5", "S1"));
        InOrder order = inOrder(client);
        order.verify(client).validateUser(any(RmsLoginRequest.class));
        order.verify(client).terminateAllSessions(any(RmsSessionMaintenanceRequest.class));
    }

    @BeforeEach
    void setUp() {
        mockClient = mock(RmsApiClient.class);
        stubSessionTermination(mockClient);
        RmsApiResponse accepted = new RmsApiResponse();
        accepted.setErrorNo("0");
        accepted.setUserId("SREEJU");
        accepted.setSrvcName("ATVLDTUSER");
        accepted.setUserName("SREEJU KRISHNAN");
        accepted.setRoleId("SR-DCM|DCM");
        accepted.setEmail("krishnan.sreeju@gmail.com");
        accepted.setMobileNo("9910303868");
        when(mockClient.validateUser(any(RmsLoginRequest.class))).thenReturn(accepted);
        when(mockClient.generateOtp(any(RmsOtpGenerateRequest.class))).thenReturn(accepted);
        when(mockClient.verifyOtp(any(RmsOtpVerifyRequest.class))).thenReturn(accepted);
        when(mockClient.validateUser(argThat(req -> req != null && "TIMEOUT".equals(req.getF_USERID()))))
                .thenThrow(new RmsApiException("Connection timed out"));
        orchestrator = new RmsAuthOrchestrator(mockClient, "FreightCodeGenerator", "1.1.1.1");
    }

    // ─────────────────────────────────────────────────────────────
    // Credential validation tests
    // ─────────────────────────────────────────────────────────────
    @Test
    void validateCredentials_terminatesPriorSessionsAndSendsHttpSessionIdAndDynamicClientId() {
        RmsApiResponse loginResponse = new RmsApiResponse();
        loginResponse.setErrorNo("0");
        loginResponse.setUserId("SREEJU");
        loginResponse.setSrvcName("ATVLDTUSER");
        loginResponse.setRoleId("SR-DCM");
        loginResponse.setSesnNumb("202");
        when(mockClient.validateUser(any())).thenReturn(loginResponse);

        RmsAuthSessionContext ctx = orchestrator.validateCredentials(
                "SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID);

        assertNotNull(ctx);
        assertEquals("202", ctx.getSessionNumber());
        assertEquals("192.168.1.100", ctx.getClientId());
        assertEquals("202", ctx.getLoginRequest().getF_SESNNUMB());
        assertEquals("192.168.1.100", ctx.getLoginRequest().getF_CLNTID());

        InOrder order = inOrder(mockClient);
        order.verify(mockClient).validateUser(argThat((RmsLoginRequest req) ->
                "SREEJU".equals(req.getF_USERID())
                        && TEST_CLIENT_ID.equals(req.getF_CLNTID())
                        && HTTP_SESSION_ID.equals(req.getF_SESNNUMB())));
        order.verify(mockClient).terminateAllSessions(argThat((RmsSessionMaintenanceRequest req) ->
                "SREEJU".equals(req.getF_USERID())
                        && "FRT_CODE".equals(req.getF_CLNTID())));
        verifyNoMoreInteractions(mockClient);
    }

    @Test
    void validateCredentials_requiresAnHttpSessionIdBeforeCallingRms() {
        assertThrows(IllegalArgumentException.class, () ->
                orchestrator.validateCredentials("SREEJU", "test@123", "TKD", TEST_CLIENT_ID, " "));

        verifyNoInteractions(mockClient);
    }

    // ─────────────────────────────────────────────────────────────
    // Test 1: Valid Senior DCM Login Flow (End-to-End Mock)
    // ─────────────────────────────────────────────────────────────
    @Test
    void test1_validSeniorDcmLogin_succeedsEndToEnd() {
        // Step 1: Validate credentials + valid division
        RmsAuthSessionContext ctx = orchestrator.validateCredentials("SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID);
        assertNotNull(ctx);
        assertEquals(RmsAuthSessionContext.Step.CREDENTIALS_VALIDATED, ctx.getStep());
        assertEquals("SREEJU", ctx.getUserId());
        assertTrue(ctx.getDesignations().contains("SR-DCM"));

        // Step 2: Select SR-DCM designation -> triggers OTP
        orchestrator.selectDesignationAndGenerateOtp(ctx, "SR-DCM", "127.0.0.1");
        assertEquals(RmsAuthSessionContext.Step.OTP_PENDING, ctx.getStep());
        assertEquals("SR-DCM", ctx.getSelectedDesignation());

        verify(mockClient, times(1)).generateOtp(argThat(req ->
                "SREEJU".equals(req.getF_USERID())
                        && "1.1.1.1".equals(req.getF_CLNTID())
                        && "FreightCodeGenerator".equals(req.getF_CNSR())
                        && "9910303868".equals(req.getF_NEWRRNUMB())
                        && "krishnan.sreeju@gmail.com".equals(req.getF_NEWRRTYPE())
                        && "GNRTOTP".equals(req.getF_SRVCNAME())
                        && "APP_LOGIN".equals(req.getF_AJSTFLAG())));

        AuthUserDto user = orchestrator.verifyOtp(ctx, "59521", "127.0.0.1");
        assertNotNull(user);
        assertEquals("SREEJU", user.getUserId());
        assertEquals("SR-DCM", user.getUserRole());
        verify(mockClient).verifyOtp(argThat(req ->
                "SREEJU".equals(req.getF_USERID())
                        && "1.1.1.1".equals(req.getF_CLNTID())
                        && "59521".equals(req.getF_DOMN())
                        && "59521".equals(req.getF_SRVC())
                        && "VLDTOTP".equals(req.getF_SRVCNAME())
                        && "APP_LOGIN".equals(req.getF_AJSTFLAG())));
    }

    // ─────────────────────────────────────────────────────────────
    // Test 2: Invalid Password Fails
    // ─────────────────────────────────────────────────────────────
    @Test
    void test2_invalidPassword_failsAuthentication() {
        RmsApiResponse rejected = new RmsApiResponse();
        rejected.setErrorNo("YOUR USER ID OR PASSWORD IS INCORRECT.");
        when(mockClient.validateUser(any(RmsLoginRequest.class))).thenReturn(rejected);

        RmsAuthOrchestrator.InvalidRmsCredentialsException exception = assertThrows(
                RmsAuthOrchestrator.InvalidRmsCredentialsException.class,
                () -> orchestrator.validateCredentials("SREEJU", "wrong", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID));
        assertEquals("YOUR USER ID OR PASSWORD IS INCORRECT.", exception.getMessage());
    }

    // ─────────────────────────────────────────────────────────────
    // Test 3: Invalid Division Code Fails
    // ─────────────────────────────────────────────────────────────
    @Test
    void test3_divisionCodeIsValidatedByRms() {
        orchestrator.validateCredentials("SREEJU", "test@123", "UNKNOWN_DIV_999", TEST_CLIENT_ID, HTTP_SESSION_ID);
        verify(mockClient).validateUser(argThat(req -> "UNKNOWN_DIV_999".equals(req.getF_LOCN())));
    }

    // ─────────────────────────────────────────────────────────────
    // Test 4: Unknown User ID Fails
    // ─────────────────────────────────────────────────────────────
    @Test
    void test4_unknownUserId_failsAuthentication() {
        RmsApiResponse rejected = new RmsApiResponse();
        rejected.setErrorNo("1");
        rejected.setMessage("User not found.");
        when(mockClient.validateUser(any(RmsLoginRequest.class))).thenReturn(rejected);

        assertThrows(RmsAuthOrchestrator.InvalidRmsCredentialsException.class, () ->
                orchestrator.validateCredentials("UNKNOWN", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID)
        );
    }

    @Test
    void validateCredentials_userNotRegisteredForDivisionReturnsHelpfulMessage() {
        RmsApiResponse rejectedByCode = new RmsApiResponse();
        rejectedByCode.setErrorNo("70001");
        RmsApiResponse rejectedByText = new RmsApiResponse();
        rejectedByText.setErrorNo("1");
        rejectedByText.setMessage("[APP]--USERID IS NOT VALID#;");
        when(mockClient.validateUser(any(RmsLoginRequest.class)))
                .thenReturn(rejectedByCode, rejectedByText);

        String expectedMessage = "This User ID is not registered for division DHN. "
                + "Check the division code or contact the RMS administrator.";
        for (int attempt = 0; attempt < 2; attempt++) {
            RmsAuthOrchestrator.InvalidRmsCredentialsException exception = assertThrows(
                    RmsAuthOrchestrator.InvalidRmsCredentialsException.class,
                    () -> orchestrator.validateCredentials(
                            "SREEJU", "test@123", " dhn ", TEST_CLIENT_ID, HTTP_SESSION_ID));
            assertEquals(expectedMessage, exception.getMessage());
        }

        verify(mockClient, times(2)).validateUser(argThat(req -> "DHN".equals(req.getF_LOCN())));
    }

    // ─────────────────────────────────────────────────────────────
    // Test 5: Valid non-SR-DCM designation can complete OTP authentication
    // ─────────────────────────────────────────────────────────────
    @Test
    void test5_nonSrDcmDesignation_canAuthenticate() {
        RmsAuthSessionContext ctx = orchestrator.validateCredentials("SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID);
        orchestrator.selectDesignationAndGenerateOtp(ctx, "DCM", "127.0.0.1");

        assertEquals(RmsAuthSessionContext.Step.OTP_PENDING, ctx.getStep());
        assertEquals("DCM", ctx.getSelectedDesignation());
        AuthUserDto user = orchestrator.verifyOtp(ctx, "59521", "127.0.0.1");
        assertEquals("DCM", user.getUserRole());
        assertEquals("DCM", user.getDesignation());
        assertEquals("DCM", ctx.getLoginRequest().getF_ROLEID());
    }

    @Test
    void verifyOtp_requiresAnRmsReturnedDesignationToBeSelected() {
        RmsAuthSessionContext ctx = orchestrator.validateCredentials("SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID);

        assertThrows(RmsAuthOrchestrator.InvalidRmsCredentialsException.class,
                () -> orchestrator.verifyOtp(ctx, "59521", "127.0.0.1"));
        verify(mockClient, never()).verifyOtp(any(RmsOtpVerifyRequest.class));
    }

    // ─────────────────────────────────────────────────────────────
    // Test 6: Invalid OTP Fails Verification
    // ─────────────────────────────────────────────────────────────
    @Test
    void test6_invalidOtp_failsVerification() {
        RmsAuthSessionContext ctx = orchestrator.validateCredentials("SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID);
        orchestrator.selectDesignationAndGenerateOtp(ctx, "SR-DCM", "127.0.0.1");

        RmsApiResponse rejected = new RmsApiResponse();
        rejected.setErrorNo("1");
        rejected.setRmrk("INVALID OTP");
        when(mockClient.verifyOtp(any(RmsOtpVerifyRequest.class))).thenReturn(rejected);

        assertThrows(RmsAuthOrchestrator.InvalidRmsCredentialsException.class, () ->
                orchestrator.verifyOtp(ctx, "000000", "127.0.0.1")
        );
        verify(mockClient).verifyOtp(argThat(req -> "000000".equals(req.getF_DOMN())
                && "000000".equals(req.getF_SRVC())));
    }

    // ─────────────────────────────────────────────────────────────
    // Test 7: Simulated Service Timeout / Unavailable
    // ─────────────────────────────────────────────────────────────
    @Test
    void test7_serviceTimeout_throwsRmsApiException() {
        assertThrows(RmsApiException.class, () ->
                orchestrator.validateCredentials("TIMEOUT", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID)
        );
    }

    // ─────────────────────────────────────────────────────────────
    // Test 8: Masked contact formatting
    // ─────────────────────────────────────────────────────────────
    @Test
    void testMaskedContactFormatting() {
        RmsAuthSessionContext ctx = orchestrator.validateCredentials("SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID);
        String masked = orchestrator.getMaskedContact(ctx);
        assertNotNull(masked);
        assertTrue(masked.contains("******3868"));
        assertTrue(masked.contains("@gmail.com"));
    }

    // ─────────────────────────────────────────────────────────────
    // Test 9: Live Mode with Real RMS API Client (End-to-End Flow)
    // ─────────────────────────────────────────────────────────────
    @Test
    void test9_liveMode_validCredentials_advancesToDesignation() {
        RmsApiClient clientMock = mock(RmsApiClient.class);
        stubSessionTermination(clientMock);
        RmsAuthOrchestrator liveOrchestrator = new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");
        RmsApiResponse successResponse = new RmsApiResponse();
        successResponse.setErrorNo("0");
        successResponse.setRmrk("SUCCESS");
        successResponse.setUserId("SREEJU");
        successResponse.setSrvcName("ATVLDTUSER");
        successResponse.setUserName("SREEJU KRISHNAN");
        successResponse.setRoleId("SR-DCM|DCM");
        successResponse.setEmail("krishnan.sreeju@gmail.com");
        successResponse.setMobileNo("9910303868");

        when(clientMock.validateUser(any(RmsLoginRequest.class))).thenReturn(successResponse);

        RmsAuthSessionContext ctx = liveOrchestrator.validateCredentials(
                "SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID);
        assertNotNull(ctx);
        assertEquals("SREEJU", ctx.getUserId());
        assertEquals("SREEJU KRISHNAN", ctx.getUserName());
        assertEquals(2, ctx.getDesignations().size());
        assertTrue(ctx.getDesignations().contains("SR-DCM"));
        assertTrue(ctx.getDesignations().contains("DCM"));
        org.mockito.ArgumentCaptor<RmsLoginRequest> requestCaptor = forClass(RmsLoginRequest.class);
        verify(clientMock).validateUser(requestCaptor.capture());
        assertEquals("SREEJU", requestCaptor.getValue().getF_USERID());
        assertEquals("test@123", requestCaptor.getValue().getF_PSWD());
        assertEquals(HTTP_SESSION_ID, requestCaptor.getValue().getF_SESNNUMB());
    }

    @Test
    void test10_liveMode_invalidCredentials_rejectedWithoutMockFallback() {
        RmsApiClient clientMock = mock(RmsApiClient.class);
        stubSessionTermination(clientMock);
        RmsAuthOrchestrator liveOrchestrator = new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");

        RmsApiResponse failResponse = new RmsApiResponse();
        failResponse.setErrorNo("1");
        failResponse.setUserId("SREEJU");
        failResponse.setSrvcName("ATVLDTUSER");
        failResponse.setRmrk("INVALID USER ID OR PASSWORD");

        when(clientMock.validateUser(any(RmsLoginRequest.class))).thenReturn(failResponse);

        assertThrows(RmsAuthOrchestrator.InvalidRmsCredentialsException.class, () ->
                liveOrchestrator.validateCredentials(
                        "SREEJU", "wrongpass", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID)
        );
        verify(clientMock).validateUser(any(RmsLoginRequest.class));
    }

    @Test
    void successfulRmsStatusWithoutRolesDoesNotAdvanceToDesignation() {
        RmsApiClient clientMock = mock(RmsApiClient.class);
        stubSessionTermination(clientMock);
        RmsAuthOrchestrator liveOrchestrator =
                new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");
        RmsApiResponse successWithoutRoles = new RmsApiResponse();
        successWithoutRoles.setErrorNo("0");
        successWithoutRoles.setUserId("SREEJU");
        successWithoutRoles.setSrvcName("ATVLDTUSER");
        when(clientMock.validateUser(any(RmsLoginRequest.class))).thenReturn(successWithoutRoles);

        assertThrows(RmsAuthOrchestrator.InvalidRmsCredentialsException.class, () ->
                liveOrchestrator.validateCredentials(
                        "SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID));
    }

    @Test
    void test11_liveMode_serverUnavailable_throwsApiExceptionWithoutMockFallback() {
        RmsApiClient clientMock = mock(RmsApiClient.class);
        stubSessionTermination(clientMock);
        RmsAuthOrchestrator liveOrchestrator = new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");

        when(clientMock.validateUser(any(RmsLoginRequest.class)))
                .thenThrow(new RmsApiException("Connection timed out"));

        RmsApiException ex = assertThrows(RmsApiException.class, () ->
                liveOrchestrator.validateCredentials(
                        "SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID)
        );
        assertTrue(ex.getMessage().contains("Connection timed out"));
        verify(clientMock).validateUser(any(RmsLoginRequest.class));
    }

    @Test
    void test12_liveMode_otpGenerationAndVerification_succeeds() {
        RmsApiClient clientMock = mock(RmsApiClient.class);
        stubSessionTermination(clientMock);
        RmsAuthOrchestrator liveOrchestrator = new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");

        RmsAuthSessionContext ctx = new RmsAuthSessionContext();
        ctx.setUserId("SREEJU");
        ctx.setUserName("SREEJU KRISHNAN");
        ctx.setEmail("krishnan.sreeju@gmail.com");
        ctx.setMobileNo("9910303868");
        ctx.setDesignations(java.util.Collections.singletonList("SR-DCM"));
        ctx.setStep(RmsAuthSessionContext.Step.CREDENTIALS_VALIDATED);

        RmsApiResponse otpGenResponse = new RmsApiResponse();
        otpGenResponse.setErrorNo("0");
        otpGenResponse.setRmrk("OTP GENERATED SUCCESSFULLY");
        when(clientMock.generateOtp(any(RmsOtpGenerateRequest.class))).thenReturn(otpGenResponse);

        liveOrchestrator.selectDesignationAndGenerateOtp(ctx, "SR-DCM", "127.0.0.1");
        assertEquals(RmsAuthSessionContext.Step.OTP_PENDING, ctx.getStep());
        verify(clientMock).generateOtp(argThat(req -> "GNRTOTP".equals(req.getF_SRVCNAME())));

        RmsApiResponse otpVerifyResponse = new RmsApiResponse();
        otpVerifyResponse.setErrorNo("0");
        otpVerifyResponse.setRmrk("OTP VERIFIED");
        when(clientMock.verifyOtp(any(RmsOtpVerifyRequest.class))).thenReturn(otpVerifyResponse);

        AuthUserDto user = liveOrchestrator.verifyOtp(ctx, "59521", "127.0.0.1");
        assertNotNull(user);
        assertEquals("SREEJU", user.getUserId());
        assertEquals("SR-DCM", user.getUserRole());
        verify(clientMock).verifyOtp(any(RmsOtpVerifyRequest.class));
    }

    @Test
    void resendOtp_isBlockedForOneMinuteAfterSuccessfulInitialGeneration() {
        RmsApiClient clientMock = mock(RmsApiClient.class);
        stubSessionTermination(clientMock);
        RmsApiResponse successResponse = new RmsApiResponse();
        successResponse.setErrorNo("0");
        when(clientMock.generateOtp(any(RmsOtpGenerateRequest.class))).thenReturn(successResponse);
        RmsAuthOrchestrator liveOrchestrator =
                new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");

        RmsAuthSessionContext ctx = new RmsAuthSessionContext();
        ctx.setUserId("SREEJU");
        ctx.setDesignations(java.util.Collections.singletonList("SR-DCM"));
        ctx.setStep(RmsAuthSessionContext.Step.CREDENTIALS_VALIDATED);

        liveOrchestrator.selectDesignationAndGenerateOtp(ctx, "SR-DCM", "127.0.0.1");

        assertEquals(RmsAuthOrchestrator.OTP_RESEND_COOLDOWN_SECONDS,
                liveOrchestrator.getResendCooldownSeconds("sreeju"));
        RmsAuthOrchestrator.OtpResendCooldownException exception = assertThrows(
                RmsAuthOrchestrator.OtpResendCooldownException.class,
                () -> liveOrchestrator.resendOtp(ctx, "127.0.0.1"));
        assertTrue(exception.getRetryAfterSeconds() > 0);

        RmsAuthSessionContext secondContext = new RmsAuthSessionContext();
        secondContext.setUserId("SREEJU");
        secondContext.setDesignations(java.util.Collections.singletonList("SR-DCM"));
        secondContext.setStep(RmsAuthSessionContext.Step.CREDENTIALS_VALIDATED);
        assertThrows(RmsAuthOrchestrator.OtpResendCooldownException.class,
                () -> liveOrchestrator.selectDesignationAndGenerateOtp(
                        secondContext, "SR-DCM", "127.0.0.1"));
        verify(clientMock, times(1)).generateOtp(any(RmsOtpGenerateRequest.class));
    }

    @Test
    void subsequentLoginUsesInitialGenerationOperationAgainAfterCooldown() {
        RmsApiClient clientMock = mock(RmsApiClient.class);
        stubSessionTermination(clientMock);
        RmsApiResponse successResponse = new RmsApiResponse();
        successResponse.setErrorNo("0");
        when(clientMock.generateOtp(any(RmsOtpGenerateRequest.class))).thenReturn(successResponse);
        RmsAuthOrchestrator liveOrchestrator =
                new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");

        RmsAuthSessionContext firstContext = new RmsAuthSessionContext();
        firstContext.setUserId("SREEJU");
        firstContext.setDesignations(java.util.Collections.singletonList("SR-DCM"));
        firstContext.setStep(RmsAuthSessionContext.Step.CREDENTIALS_VALIDATED);
        liveOrchestrator.selectDesignationAndGenerateOtp(firstContext, "SR-DCM", "127.0.0.1");

        liveOrchestrator.clearCooldownForTesting("SREEJU");

        RmsAuthSessionContext secondContext = new RmsAuthSessionContext();
        secondContext.setUserId("SREEJU");
        secondContext.setDesignations(java.util.Collections.singletonList("SR-DCM"));
        secondContext.setStep(RmsAuthSessionContext.Step.CREDENTIALS_VALIDATED);
        liveOrchestrator.selectDesignationAndGenerateOtp(secondContext, "SR-DCM", "127.0.0.1");

        org.mockito.ArgumentCaptor<RmsOtpGenerateRequest> requestCaptor =
                forClass(RmsOtpGenerateRequest.class);
        verify(clientMock, times(2)).generateOtp(requestCaptor.capture());
        assertEquals("GNRTOTP", requestCaptor.getAllValues().get(0).getF_SRVCNAME());
        assertEquals("GNRTOTP", requestCaptor.getAllValues().get(1).getF_SRVCNAME());
    }

    @Test
    void repeatedInitialGenerationDoesNotCallRmsAgainOnceOtpIsPending() {
        RmsApiClient clientMock = mock(RmsApiClient.class);
        stubSessionTermination(clientMock);
        RmsApiResponse successResponse = new RmsApiResponse();
        successResponse.setErrorNo("0");
        when(clientMock.generateOtp(any(RmsOtpGenerateRequest.class))).thenReturn(successResponse);
        RmsAuthOrchestrator liveOrchestrator =
                new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");

        RmsAuthSessionContext ctx = new RmsAuthSessionContext();
        ctx.setUserId("SREEJU");
        ctx.setDesignations(java.util.Collections.singletonList("SR-DCM"));
        ctx.setStep(RmsAuthSessionContext.Step.CREDENTIALS_VALIDATED);

        liveOrchestrator.selectDesignationAndGenerateOtp(ctx, "SR-DCM", "127.0.0.1");

        assertThrows(RmsAuthOrchestrator.InvalidRmsCredentialsException.class,
                () -> liveOrchestrator.selectDesignationAndGenerateOtp(ctx, "SR-DCM", "127.0.0.1"));
        verify(clientMock, times(1)).generateOtp(any(RmsOtpGenerateRequest.class));
    }

    @Test
    void test13_liveMode_roleIdAsJsonArray_parsesSuccessfully() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        String jsonResponse = "{\n" +
                "  \"F_ERRORNO\": 0,\n" +
                "  \"F_RMRK\": \"SUCCESS\",\n" +
                "  \"F_USERID\": \"SREEJU\",\n" +
                "  \"F_SRVCNAME\": \"ATVLDTUSER\",\n" +
                "  \"F_ROLEID\": [\"SR-DCM\", \"DCM\"]\n" +
                "}";

        RmsApiResponse parsed = mapper.readValue(jsonResponse, RmsApiResponse.class);
        assertTrue(parsed.isSuccess());
        assertEquals(2, parsed.extractAllDesignations().size());
        assertTrue(parsed.extractAllDesignations().contains("SR-DCM"));
        assertTrue(parsed.extractAllDesignations().contains("DCM"));

        RmsApiClient clientMock = mock(RmsApiClient.class);

        stubSessionTermination(clientMock);
        when(clientMock.validateUser(any(RmsLoginRequest.class))).thenReturn(parsed);

        RmsAuthOrchestrator liveOrchestrator = new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");
        RmsAuthSessionContext ctx = liveOrchestrator.validateCredentials(
                "SREEJU", "test@123", "CSTM", TEST_CLIENT_ID, HTTP_SESSION_ID);

        assertNotNull(ctx);
        assertEquals("SREEJU", ctx.getUserId());
        assertEquals(2, ctx.getDesignations().size());
        assertTrue(ctx.getDesignations().contains("SR-DCM"));
    }

    @Test
    void test14_liveMode_roleIdAsJsonArrayOfObjects_parsesSuccessfully() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        String jsonResponse = "{\n" +
                "  \"F_ERRORNO\": \"0\",\n" +
                "  \"F_RMRK\": \"SUCCESS\",\n" +
                "  \"F_USERID\": \"SREEJU\",\n" +
                "  \"F_SRVCNAME\": \"ATVLDTUSER\",\n" +
                "  \"F_ROLEID\": [\n" +
                "    {\"ROLEID\": \"SR-DCM\", \"ROLEDESC\": \"Senior DCM\"},\n" +
                "    {\"ROLEID\": \"DCM\", \"ROLEDESC\": \"Divisional Commercial Manager\"}\n" +
                "  ]\n" +
                "}";

        RmsApiResponse parsed = mapper.readValue(jsonResponse, RmsApiResponse.class);
        assertTrue(parsed.isSuccess());
        assertEquals(2, parsed.extractAllDesignations().size());
        assertTrue(parsed.extractAllDesignations().contains("SR-DCM"));
        assertTrue(parsed.extractAllDesignations().contains("DCM"));
    }

    @Test
    void credentialValidationRequiresEmptyOrZeroErrorFieldAndUsesOnlyRoleId() throws Exception {
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        RmsApiResponse success = mapper.readValue(
                "{\"F_ERORNO\":\"\",\"F_MESGTEXT\":\"\",\"F_ACINFLAG\":\"Y\","
                        + "\"F_USERID\":\"SREEJU\",\"F_SRVCNAME\":\"ATVLDTUSER\","
                        + "\"F_ROLEID\":[\" SR-DCM  \",\"DCM  \"],\"F_DESIG\":[\"NOT-A-ROLE\"]}",
                RmsApiResponse.class);

        assertTrue(success.isCredentialValidationSuccessful("SREEJU"));
        assertEquals(java.util.Arrays.asList("SR-DCM", "DCM"), success.extractRoleIds());

        RmsApiResponse withoutErrorCode = mapper.readValue(
                "{\"F_ACINFLAG\":\"Y\",\"F_USERID\":\"SREEJU\",\"F_SRVCNAME\":\"ATVLDTUSER\","
                        + "\"F_PSWD\":\"echoed-value\",\"F_ROLEID\":[\"SR-DCM\"]}", RmsApiResponse.class);
        assertFalse(withoutErrorCode.isCredentialValidationSuccessful("SREEJU"));

        RmsApiResponse malformedErrorCode = mapper.readValue(
                "{\"F_ERORNO\":{},\"F_USERID\":\"SREEJU\",\"F_SRVCNAME\":\"ATVLDTUSER\","
                        + "\"F_ROLEID\":[\"SR-DCM\"]}",
                RmsApiResponse.class);
        assertFalse(malformedErrorCode.isCredentialValidationSuccessful("SREEJU"));

        RmsApiResponse rejected = mapper.readValue(
                "{\"F_ERORNO\":\"YOUR USER ID OR PASSWORD IS INCORRECT\","
                        + "\"F_USERID\":\"SREEJU\",\"F_SRVCNAME\":\"ATVLDTUSER\","
                        + "\"F_ROLEID\":[\"SR-DCM\"]}",
                RmsApiResponse.class);
        assertFalse(rejected.isCredentialValidationSuccessful("SREEJU"));

        RmsApiResponse contradictory = mapper.readValue(
                "{\"F_ERORNO\":\"0\",\"F_MESGTEXT\":\"Invalid credentials\","
                        + "\"F_USERID\":\"SREEJU\",\"F_SRVCNAME\":\"ATVLDTUSER\","
                        + "\"F_ROLEID\":[\"SR-DCM\"]}",
                RmsApiResponse.class);
        assertFalse(contradictory.isCredentialValidationSuccessful("SREEJU"));
    }

    @Test
    void liveMode_emptyErrorNoForGnrtOtpAcknowledgement_advancesToOtpVerification() throws Exception {
        String jsonResponse = "{\n" +
                "  \"F_AJSTFLAG\": \"APP_LOGIN\",\n" +
                "  \"F_CLNTID\": \"1.1.1.1\",\n" +
                "  \"F_CNSR\": \"FreightCodeGenerator\",\n" +
                "  \"F_ERRORNO\": \"\",\n" +
                "  \"F_NEWRRNUMB\": \"9910303868\",\n" +
                "  \"F_NEWRRTYPE\": \"krishnan.sreeju@gmail.com\",\n" +
                "  \"F_USERID\": \"SREEJU\",\n" +
                "  \"F_SRVCNAME\": \"GNRTOTP\"\n" +
                "}";
        RmsApiResponse response = new com.fasterxml.jackson.databind.ObjectMapper()
                .readValue(jsonResponse, RmsApiResponse.class);
        assertFalse(response.isSuccess());
        assertTrue(response.isOtpGenerationAccepted("SREEJU"));
        assertFalse(response.isOtpGenerationAccepted("OTHERUSER"));

        RmsApiClient clientMock = mock(RmsApiClient.class);

        stubSessionTermination(clientMock);
        when(clientMock.generateOtp(any(RmsOtpGenerateRequest.class))).thenReturn(response);
        RmsAuthOrchestrator liveOrchestrator =
                new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");
        RmsAuthSessionContext ctx = new RmsAuthSessionContext();
        ctx.setUserId("SREEJU");
        ctx.setEmail("krishnan.sreeju@gmail.com");
        ctx.setMobileNo("9910303868");
        ctx.setDesignations(java.util.Collections.singletonList("SR-DCM"));
        ctx.setStep(RmsAuthSessionContext.Step.CREDENTIALS_VALIDATED);

        liveOrchestrator.selectDesignationAndGenerateOtp(ctx, "SR-DCM", "127.0.0.1");

        assertEquals(RmsAuthSessionContext.Step.OTP_PENDING, ctx.getStep());
        verify(clientMock).generateOtp(any(RmsOtpGenerateRequest.class));
    }

    @Test
    void otpGenerationAcknowledgementWithFailureRemark_isRejected() throws Exception {
        String jsonResponse = "{\n" +
                "  \"F_ERRORNO\": \"\",\n" +
                "  \"F_RMRK\": \"OTP generation failed\",\n" +
                "  \"F_USERID\": \"SREEJU\",\n" +
                "  \"F_SRVCNAME\": \"GNRTOTP\"\n" +
                "}";
        RmsApiResponse response = new com.fasterxml.jackson.databind.ObjectMapper()
                .readValue(jsonResponse, RmsApiResponse.class);

        assertFalse(response.isOtpGenerationAccepted("SREEJU"));
    }

    @Test
    void otpGenerationAcknowledgementWithoutServiceOrErrorFields_isAcceptedForMatchingUser() throws Exception {
        String jsonResponse = "{\n" +
                "  \"F_USERID\": \"SREEJU\"\n" +
                "}";
        RmsApiResponse response = new com.fasterxml.jackson.databind.ObjectMapper()
                .readValue(jsonResponse, RmsApiResponse.class);

        assertTrue(response.isOtpGenerationAccepted("SREEJU"));
        assertFalse(response.isOtpGenerationAccepted("OTHERUSER"));
    }

    @Test
    void resendOtp_usesRegnrtOtpServiceName() {
        RmsApiClient clientMock = mock(RmsApiClient.class);
        stubSessionTermination(clientMock);
        RmsApiResponse successResponse = new RmsApiResponse();
        successResponse.setErrorNo("0");
        when(clientMock.generateOtp(any(RmsOtpGenerateRequest.class))).thenReturn(successResponse);

        RmsAuthOrchestrator liveOrchestrator =
                new RmsAuthOrchestrator(clientMock, "FreightCodeGenerator", "1.1.1.1");
        RmsAuthSessionContext ctx = new RmsAuthSessionContext();
        ctx.setUserId("SREEJU");
        ctx.setSelectedDesignation("SR-DCM");
        ctx.setDesignations(java.util.Collections.singletonList("SR-DCM"));
        ctx.setEmail("krishnan.sreeju@gmail.com");
        ctx.setMobileNo("9910303868");
        ctx.setStep(RmsAuthSessionContext.Step.OTP_PENDING);

        liveOrchestrator.resendOtp(ctx, "127.0.0.1");

        verify(clientMock).generateOtp(argThat(req -> "REGNRTOTP".equals(req.getF_SRVCNAME())
                && "SREEJU".equals(req.getF_USERID())
                && "1.1.1.1".equals(req.getF_CLNTID())
                && "FreightCodeGenerator".equals(req.getF_CNSR())
                && "9910303868".equals(req.getF_NEWRRNUMB())
                && "krishnan.sreeju@gmail.com".equals(req.getF_NEWRRTYPE())));
    }

    @Test
    void resendOtp_blankErrorNoRegnrtOtpAcknowledgement_isAccepted() throws Exception {
        String jsonResponse = "{\n" +
                "  \"F_ERRORNO\": \"\",\n" +
                "  \"F_USERID\": \"SREEJU\",\n" +
                "  \"F_SRVCNAME\": \"REGNRTOTP\"\n" +
                "}";
        RmsApiResponse response = new com.fasterxml.jackson.databind.ObjectMapper()
                .readValue(jsonResponse, RmsApiResponse.class);

        assertTrue(response.isOtpGenerationAccepted("SREEJU"));
    }

    @Test
    void scenario9_anyReturnedDesignationCanProceedToOtp() {
        RmsAuthSessionContext ctx1 = orchestrator.validateCredentials(
                "SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID);
        assertDoesNotThrow(() ->
                orchestrator.selectDesignationAndGenerateOtp(ctx1, "SR-DCM", "127.0.0.1"));
        assertEquals(RmsAuthSessionContext.Step.OTP_PENDING, ctx1.getStep());

        orchestrator.clearCooldownForTesting("SREEJU");
        RmsAuthSessionContext ctx2 = orchestrator.validateCredentials(
                "SREEJU", "test@123", "TKD", TEST_CLIENT_ID, "http-session-test-2");
        assertDoesNotThrow(() ->
                orchestrator.selectDesignationAndGenerateOtp(ctx2, "DCM", "127.0.0.1"));
        assertEquals(RmsAuthSessionContext.Step.OTP_PENDING, ctx2.getStep());
        assertEquals("DCM", ctx2.getSelectedDesignation());
        verify(mockClient, times(2)).generateOtp(any(RmsOtpGenerateRequest.class));
    }

    @Test
    void logout_invokesRmsLogoutUserWithCorrectFields() {
        RmsAuthSessionContext ctx = orchestrator.validateCredentials(
                "SREEJU", "test@123", "TKD", TEST_CLIENT_ID, HTTP_SESSION_ID);
        orchestrator.selectDesignationAndGenerateOtp(ctx, "SR-DCM", "127.0.0.1");
        orchestrator.verifyOtp(ctx, "78901", "127.0.0.1");

        RmsLoginRequest req = ctx.getLoginRequest();
        assertNotNull(req);
        assertEquals("FRT_CODE", req.getF_ENTYSRVC());
        assertEquals("SR-DCM", req.getF_ROLEID());

        RmsApiResponse logoutAccepted = new RmsApiResponse();
        logoutAccepted.setErrorNo("0");
        logoutAccepted.setStatus("S");
        logoutAccepted.setSrvcName("ATUSERLGOT");
        logoutAccepted.setRmrk("SUCCESS");
        when(mockClient.logoutUser(any(RmsLoginRequest.class))).thenReturn(logoutAccepted);

        orchestrator.logout(req, "127.0.0.1");

        verify(mockClient, times(1)).logoutUser(argThat(r ->
                "SREEJU".equals(r.getF_USERID())
                        && "TKD".equals(r.getF_LOCN())
                        && "test@123".equals(r.getF_PSWD())
                        && "SR-DCM".equals(r.getF_ROLEID())
                        && "ATUSERLGOT".equals(r.getF_SRVCNAME())
                        && "FRT_CODE".equals(r.getF_ENTYSRVC())
                        && TEST_CLIENT_ID.equals(r.getF_CLNTID())
        ));
    }

    @Test
    void logout_whenRmsReturnsError_throwsRmsApiException() {
        RmsLoginRequest req = new RmsLoginRequest();
        req.setF_USERID("SREEJU");
        req.setF_LOCN("TKD");
        req.setF_PSWD("test@123");

        RmsApiResponse logoutRejected = new RmsApiResponse();
        logoutRejected.setErrorNo("99");
        logoutRejected.setStatus("E");
        logoutRejected.setMessage("Session not active");
        when(mockClient.logoutUser(any(RmsLoginRequest.class))).thenReturn(logoutRejected);

        assertThrows(RmsApiException.class, () -> orchestrator.logout(req, "127.0.0.1"));
    }

}
