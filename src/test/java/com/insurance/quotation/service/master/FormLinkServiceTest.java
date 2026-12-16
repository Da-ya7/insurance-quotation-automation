
package com.insurance.quotation.service.master;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class FormLinkServiceTest {

    private JdbcTemplate jdbc;
    private FormLinkService formLinkService;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        formLinkService = new FormLinkService(
                jdbc,
                "http://localhost:4200/form",
                7);
    }

    @Test
    void firstClaimShouldSucceed() {

        when(jdbc.update(
                anyString(),
                any(Object[].class)))
                .thenReturn(1);

        assertTrue(formLinkService.claimForProcessing(100L));

        verify(jdbc).update(
                anyString(),
                eq(100L));
    }

    @Test
    void duplicateClaimShouldFail() {

        when(jdbc.update(
                anyString(),
                any(Object[].class)))
                .thenReturn(0);

        assertFalse(formLinkService.claimForProcessing(100L));
    }

    @Test
    void releaseProcessingClaimShouldExecuteUpdate() {

        when(jdbc.update(
                anyString(),
                any(Object[].class)))
                .thenReturn(1);

        assertDoesNotThrow(
                () -> formLinkService.releaseProcessingClaim(100L));

        verify(jdbc).update(
                anyString(),
                eq(100L));
    }

    @Test
    void markUsedShouldFailWhenProcessingClaimIsMissing() {

        when(jdbc.update(
                anyString(),
                any(Object[].class)))
                .thenReturn(0);

        assertThrows(
                IllegalStateException.class,
                () -> formLinkService.markUsed(100L));
    }

    @Test
    void markUsedShouldSucceedWhenProcessingClaimExists() {

        when(jdbc.update(
                anyString(),
                any(Object[].class)))
                .thenReturn(1);

        assertDoesNotThrow(
                () -> formLinkService.markUsed(100L));
    }
}
