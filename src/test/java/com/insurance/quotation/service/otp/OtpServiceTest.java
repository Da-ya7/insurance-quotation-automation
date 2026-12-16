
package com.insurance.quotation.service.otp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OtpServiceTest {

    private static class TestClock extends Clock {
        Instant now = Instant.parse("2026-10-29T10:00:00Z");

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }
    }

    private final List<String> sent = new ArrayList<>();

    private TestClock clock;
    private OtpService service;

    @BeforeEach
    void setUp() {
        sent.clear();
        clock = new TestClock();

        service = new OtpService(
                (phone, message) -> sent.add(phone + "|" + message),
                clock);
    }

    private String lastCode() {
        Matcher matcher = Pattern.compile("code is (\\d{6})")
                .matcher(sent.get(sent.size() - 1));

        assertTrue(matcher.find());
        return matcher.group(1);
    }

    private String createVerifiedPhoneToken() {
        OtpService.NewCustomerSendResult sendResult =
                service.sendNewCustomerOtp("9876543210");

        OtpService.NewCustomerVerifyResult verifyResult =
                service.verifyNewCustomerOtp(
                        sendResult.challengeId(),
                        lastCode());

        assertTrue(verifyResult.verified());
        assertNotNull(verifyResult.verificationToken());

        return verifyResult.verificationToken();
    }

    // ================================================================
    // EXISTING OTP TESTS
    // ================================================================

    @Test
    void correctCodeVerifiesAndUnlocksTheLink() {
        OtpService.SendResult result =
                service.send("tok", "9876543210");

        assertEquals("XXXXXX3210", result.phoneMasked());
        assertFalse(service.isVerified("tok"));

        assertTrue(service.verify("tok", lastCode()).verified());
        assertTrue(service.isVerified("tok"));

        clock.advance(Duration.ofMinutes(31));

        assertFalse(service.isVerified("tok"));
    }

    @Test
    void codeGoesToTheNumberOnFileNotElsewhere() {
        service.send("tok", "+91 98765 43210");

        assertTrue(sent.get(0).startsWith("+919876543210|"));
    }

    @Test
    void wrongCodeIsRejectedAndLockedAfterFiveTries() {
        service.send("tok", "9876543210");

        String wrong = lastCode().equals("000000")
                ? "111111"
                : "000000";

        OtpService.VerifyResult result = null;

        for (int i = 0; i < 5; i++) {
            result = service.verify("tok", wrong);
            assertFalse(result.verified());
        }

        assertEquals(0, result.attemptsLeft());

        assertFalse(service.verify("tok", lastCode()).verified());
        assertFalse(service.isVerified("tok"));
    }

    @Test
    void expiredCodeIsRejected() {
        service.send("tok", "9876543210");

        String code = lastCode();

        clock.advance(Duration.ofMinutes(11));

        assertFalse(service.verify("tok", code).verified());
    }

    @Test
    void onlyThreeCodesPerHour() {
        service.send("tok", "9876543210");
        service.send("tok", "9876543210");
        service.send("tok", "9876543210");

        OtpService.OtpException exception =
                assertThrows(
                        OtpService.OtpException.class,
                        () -> service.send("tok", "9876543210"));

        assertEquals(
                OtpService.Reason.TOO_MANY_REQUESTS,
                exception.getReason());

        clock.advance(Duration.ofMinutes(61));

        service.send("tok", "9876543210");
    }

    @Test
    void missingPhoneCannotReceiveACode() {
        OtpService.OtpException exception =
                assertThrows(
                        OtpService.OtpException.class,
                        () -> service.send("tok", null));

        assertEquals(
                OtpService.Reason.NO_PHONE,
                exception.getReason());
    }

    @Test
    void smsFailureIsReportedAsSendFailed() {
        OtpService failing = new OtpService(
                (phone, message) -> {
                    throw new IllegalStateException("down");
                },
                clock);

        OtpService.OtpException exception =
                assertThrows(
                        OtpService.OtpException.class,
                        () -> failing.send("tok", "9876543210"));

        assertEquals(
                OtpService.Reason.SEND_FAILED,
                exception.getReason());
    }

    @Test
    void oneLinksVerificationDoesNotUnlockAnother() {
        service.send("a", "9876543210");

        assertTrue(service.verify("a", lastCode()).verified());

        assertFalse(service.isVerified("b"));
    }

    // ================================================================
    // PHONE VERIFICATION TOKEN SECURITY TESTS
    // ================================================================

    @Test
    void consumedPhoneVerificationTokenCannotBeReused() {
        String token = createVerifiedPhoneToken();

        assertTrue(service.isPhoneVerified(token, "9876543210"));

        assertTrue(
                service.consumePhoneVerification(
                        token,
                        "9876543210"));

        assertFalse(service.isPhoneVerified(token, "9876543210"));

        assertFalse(
                service.consumePhoneVerification(
                        token,
                        "9876543210"));
    }

    @Test
    void expiredPhoneVerificationTokenCannotBeConsumed() {
        String token = createVerifiedPhoneToken();

        clock.advance(Duration.ofMinutes(30));

        assertFalse(service.isPhoneVerified(token, "9876543210"));

        assertFalse(
                service.consumePhoneVerification(
                        token,
                        "9876543210"));
    }

    @Test
    void consumingPhoneTokenRemovesIdentityAuthorization() {
        String token = createVerifiedPhoneToken();

        assertTrue(
                service.authorizeIdentityVerifiedClient(
                        token,
                        123L));

        assertEquals(
                123L,
                service.getIdentityVerifiedClientId(token));

        assertTrue(
                service.consumePhoneVerification(
                        token,
                        "9876543210"));

        assertNull(
                service.getIdentityVerifiedClientId(token));
    }

    @Test
    void onlyOneConcurrentRequestCanConsumeTheSamePhoneToken()
            throws Exception {

        String token = createVerifiedPhoneToken();

        int threadCount = 2;

        ExecutorService executor =
                Executors.newFixedThreadPool(threadCount);

        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<Future<Boolean>> results = new ArrayList<>();

            for (int i = 0; i < threadCount; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();

                    if (!start.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
                        throw new IllegalStateException(
                                "Concurrent test did not start in time.");
                    }

                    return service.consumePhoneVerification(
                            token,
                            "9876543210");
                }));
            }

            assertTrue(
                    ready.await(
                            5,
                            java.util.concurrent.TimeUnit.SECONDS),
                    "Both threads should be ready.");

            start.countDown();

            int successCount = 0;

            for (Future<Boolean> result : results) {
                if (result.get(
                        5,
                        java.util.concurrent.TimeUnit.SECONDS)) {
                    successCount++;
                }
            }

            assertEquals(
                    1,
                    successCount,
                    "Exactly one request must consume the token.");

            assertFalse(
                    service.isPhoneVerified(
                            token,
                            "9876543210"));

        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void fiveFailedIdentityChecksInvalidatePhoneVerificationToken() {
        String token = createVerifiedPhoneToken();

        assertEquals(4, service.recordIdentityVerificationFailure(token));
        assertEquals(3, service.recordIdentityVerificationFailure(token));
        assertEquals(2, service.recordIdentityVerificationFailure(token));
        assertEquals(1, service.recordIdentityVerificationFailure(token));
        assertEquals(0, service.recordIdentityVerificationFailure(token));

        assertFalse(
                service.isPhoneVerified(
                        token,
                        "9876543210"));

        assertFalse(
                service.authorizeIdentityVerifiedClient(
                        token,
                        123L));

        assertNull(
                service.getIdentityVerifiedClientId(token));

        assertEquals(
                -1,
                service.recordIdentityVerificationFailure(token));
    }

    @Test
    void successfulIdentityAuthorizationResetsFailedAttempts() {
        String token = createVerifiedPhoneToken();

        assertEquals(4, service.recordIdentityVerificationFailure(token));
        assertEquals(3, service.recordIdentityVerificationFailure(token));

        assertTrue(
                service.authorizeIdentityVerifiedClient(
                        token,
                        123L));

        assertEquals(
                123L,
                service.getIdentityVerifiedClientId(token));

        assertEquals(
                4,
                service.recordIdentityVerificationFailure(token));
    }

    @Test
    void invalidOrExpiredTokenDoesNotCountIdentityFailures() {
        assertEquals(
                -1,
                service.recordIdentityVerificationFailure("invalid-token"));

        String token = createVerifiedPhoneToken();

        clock.advance(Duration.ofMinutes(30));

        assertEquals(
                -1,
                service.recordIdentityVerificationFailure(token));

        assertFalse(
                service.isPhoneVerified(
                        token,
                        "9876543210"));
    }
}
