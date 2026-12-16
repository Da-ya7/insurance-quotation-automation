
package com.insurance.quotation.service.master;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class MasterDataServiceRegexTest {

    private JdbcTemplate jdbc;

    private MasterDataService masterDataService;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        masterDataService = new MasterDataService(jdbc);
    }

    @Test
    void validRegexShouldAcceptMatchingIdentityNumber() {

        when(jdbc.query(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<String>>any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of("IN"));

        when(jdbc.query(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<IdentityTypeDef>>any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(
                        new IdentityTypeDef(
                                1L,
                                "IN",
                                "AADHAAR",
                                "Aadhaar",
                                "^[0-9]{12}$",
                                "123456789012",
                                true)));

        Optional<String> result =
                masterDataService.validateIdentity(
                        "IN",
                        "AADHAAR",
                        "1234 5678 9012");

        assertTrue(result.isEmpty());
    }

    @Test
    void validRegexShouldRejectNonMatchingIdentityNumber() {

        when(jdbc.query(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<String>>any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of("IN"));

        when(jdbc.query(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<IdentityTypeDef>>any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(
                        new IdentityTypeDef(
                                1L,
                                "IN",
                                "AADHAAR",
                                "Aadhaar",
                                "^[0-9]{12}$",
                                "123456789012",
                                true)));

        Optional<String> result =
                masterDataService.validateIdentity(
                        "IN",
                        "AADHAAR",
                        "ABC123");

        assertTrue(result.isPresent());
        assertTrue(result.get().contains("Aadhaar is not valid"));
    }

    @Test
    void blankRegexShouldAllowIdentityNumber() {

        when(jdbc.query(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<String>>any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of("IN"));

        when(jdbc.query(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<IdentityTypeDef>>any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(
                        new IdentityTypeDef(
                                1L,
                                "IN",
                                "AADHAAR",
                                "Aadhaar",
                                " ",
                                null,
                                true)));

        Optional<String> result =
                masterDataService.validateIdentity(
                        "IN",
                        "AADHAAR",
                        "ABC123");

        assertTrue(result.isEmpty());
    }

    @Test
    void invalidStoredRegexShouldRejectIdentityNumberSafely() {

        when(jdbc.query(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<String>>any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of("IN"));

        when(jdbc.query(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<IdentityTypeDef>>any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(
                        new IdentityTypeDef(
                                1L,
                                "IN",
                                "AADHAAR",
                                "Aadhaar",
                                "[",
                                null,
                                true)));

        Optional<String> result =
                masterDataService.validateIdentity(
                        "IN",
                        "AADHAAR",
                        "123456789012");

        assertTrue(result.isPresent());
        assertTrue(result.get().contains("Aadhaar is not valid"));
    }

    @Test
    void invalidRegexShouldBeRejectedWhenSavingIdentityType() {

        IdentityTypeDef identityType =
                new IdentityTypeDef(
                        null,
                        "IN",
                        "AADHAAR",
                        "Aadhaar",
                        "[",
                        null,
                        true);

        assertThrows(
                IllegalArgumentException.class,
                () -> masterDataService.saveIdentityType(identityType));

        verify(jdbc, never()).update(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.<Object[]>any());
    }

    @Test
    void nullRegexShouldBeAcceptedByCheckRegex() {

        assertDoesNotThrow(
                () -> MasterDataService.checkRegex(null));
    }

    @Test
    void validRegexShouldBeAcceptedByCheckRegex() {

        assertDoesNotThrow(
                () -> MasterDataService.checkRegex("^[0-9]{12}$"));
    }

    @Test
    void invalidRegexShouldBeRejectedByCheckRegex() {

        assertThrows(
                IllegalArgumentException.class,
                () -> MasterDataService.checkRegex("["));
    }
}

