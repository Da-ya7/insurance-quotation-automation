
package com.insurance.quotation.service.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.insurance.quotation.entity.QuotationRequest;
import com.insurance.quotation.entity.RequiredField;
import com.insurance.quotation.entity.enums.FieldDataType;
import com.insurance.quotation.entity.enums.FieldSource;
import com.insurance.quotation.entity.enums.RequestStatus;
import com.insurance.quotation.repository.MissingFieldRepository;
import com.insurance.quotation.repository.QuotationRequestRepository;
import com.insurance.quotation.repository.RequestFieldValueRepository;
import com.insurance.quotation.repository.RequiredFieldRepository;
import com.insurance.quotation.service.extraction.ExtractedFieldData;
import com.insurance.quotation.service.master.MasterDataService;

@ExtendWith(MockitoExtension.class)
class ValidationServiceRegexTest {

    @Mock
    private RequiredFieldRepository requiredFieldRepository;

    @Mock
    private RequestFieldValueRepository requestFieldValueRepository;

    @Mock
    private MissingFieldRepository missingFieldRepository;

    @Mock
    private QuotationRequestRepository quotationRequestRepository;

    @Mock
    private MasterDataService masterData;

    private ValidationService validationService;

    private QuotationRequest request;

    private RequiredField requiredField;

    @BeforeEach
    void setUp() {

        validationService = new ValidationService(
                requiredFieldRepository,
                requestFieldValueRepository,
                missingFieldRepository,
                quotationRequestRepository,
                masterData);

        request = new QuotationRequest();
        request.setId(100L);
        request.setPolicyType("TRAVEL");

        requiredField = new RequiredField();
        requiredField.setId(1L);
        requiredField.setFieldName("referenceCode");
        requiredField.setDisplayLabel("Reference Code");
        requiredField.setDataType(FieldDataType.TEXT);
        requiredField.setPolicyType("TRAVEL");
        requiredField.setIsActive(true);
        requiredField.setIsMandatory(true);

        when(requiredFieldRepository
                .findByIsActiveTrueOrderBySortOrderAscIdAsc())
                .thenReturn(List.of(requiredField));

        when(missingFieldRepository
                .findByQuotationRequestIdAndRequiredFieldIdAndStatus(
                        100L, 1L, "OPEN"))
                .thenReturn(List.of());
    }

    @Test
    void validRegexShouldAcceptMatchingValue() {

        requiredField.setValidationRegex("^[A-Z]{3}[0-9]{4}$");

        ValidationService.ValidationResult result =
                validationService.validate(
                        request,
                        List.of(extracted("ABC1234")));

        assertTrue(result.isValid());
        assertTrue(result.getInvalidFields().isEmpty());
        assertTrue(result.getMissingFields().isEmpty());

        assertEquals(
                RequestStatus.READY_FOR_QUOTATION,
                request.getStatus());

        verify(requestFieldValueRepository).save(any());
    }

    @Test
    void validRegexShouldRejectNonMatchingValue() {

        requiredField.setValidationRegex("^[A-Z]{3}[0-9]{4}$");

        ValidationService.ValidationResult result =
                validationService.validate(
                        request,
                        List.of(extracted("abc1234")));

        assertFalse(result.isValid());
        assertTrue(result.getMissingFields().isEmpty());
        assertEquals(1, result.getInvalidFields().size());
        assertEquals("Reference Code", result.getInvalidFields().get(0));

        assertEquals(
                RequestStatus.MISSING_INFORMATION,
                request.getStatus());
    }

    @Test
    void invalidStoredRegexShouldRejectValue() {

        requiredField.setValidationRegex("[");

        ValidationService.ValidationResult result =
                validationService.validate(
                        request,
                        List.of(extracted("ABC1234")));

        assertFalse(result.isValid());
        assertEquals(1, result.getInvalidFields().size());
        assertEquals("Reference Code", result.getInvalidFields().get(0));

        assertEquals(
                RequestStatus.MISSING_INFORMATION,
                request.getStatus());
    }

    @Test
    void blankRegexShouldAllowValueWhenDataTypeIsValid() {

        requiredField.setValidationRegex(" ");

        ValidationService.ValidationResult result =
                validationService.validate(
                        request,
                        List.of(extracted("ABC1234")));

        assertTrue(result.isValid());
        assertTrue(result.getInvalidFields().isEmpty());

        assertEquals(
                RequestStatus.READY_FOR_QUOTATION,
                request.getStatus());
    }

    private ExtractedFieldData extracted(String value) {

        return new ExtractedFieldData(
                "referenceCode",
                value,
                FieldDataType.TEXT,
                FieldSource.EMAIL_EXTRACTED,
                0.99,
                false);
    }
}
