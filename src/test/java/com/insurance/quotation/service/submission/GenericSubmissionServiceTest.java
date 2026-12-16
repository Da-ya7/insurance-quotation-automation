
package com.insurance.quotation.service.submission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.insurance.quotation.entity.Client;
import com.insurance.quotation.entity.QuotationRequest;
import com.insurance.quotation.repository.ClientRepository;
import com.insurance.quotation.repository.QuotationRepository;
import com.insurance.quotation.repository.QuotationRequestRepository;
import com.insurance.quotation.repository.RequestFieldValueRepository;
import com.insurance.quotation.repository.RequiredFieldRepository;
import com.insurance.quotation.service.client.ClientMasterService;
import com.insurance.quotation.service.master.FormLinkService;
import com.insurance.quotation.service.master.InsuranceTypeDef;
import com.insurance.quotation.service.master.MasterDataService;
import com.insurance.quotation.service.otp.OtpService;
import com.insurance.quotation.service.quotation.QuotationWorkflowService;
import com.insurance.quotation.service.usermanagement.ViewerAssignmentService;

class GenericSubmissionServiceTest {

    private FormLinkService formLinks;
    private OtpService otp;
    private MasterDataService masterData;
    private ClientMasterService clientMaster;
    private ClientRepository clientRepository;
    private QuotationRequestRepository requestRepository;
    private QuotationRepository quotationRepository;
    private RequiredFieldRepository requiredFieldRepository;
    private RequestFieldValueRepository fieldValueRepository;
    private QuotationWorkflowService workflow;
    private ViewerAssignmentService viewerAssignmentService;

    private GenericSubmissionService service;

    @BeforeEach
    void setUp() {

        formLinks = mock(FormLinkService.class);
        otp = mock(OtpService.class);
        masterData = mock(MasterDataService.class);
        clientMaster = mock(ClientMasterService.class);
        clientRepository = mock(ClientRepository.class);
        requestRepository = mock(QuotationRequestRepository.class);
        quotationRepository = mock(QuotationRepository.class);
        requiredFieldRepository = mock(RequiredFieldRepository.class);
        fieldValueRepository = mock(RequestFieldValueRepository.class);
        workflow = mock(QuotationWorkflowService.class);
        viewerAssignmentService = mock(ViewerAssignmentService.class);

        service = new GenericSubmissionService(
                formLinks,
                otp,
                masterData,
                clientMaster,
                clientRepository,
                requestRepository,
                quotationRepository,
                requiredFieldRepository,
                fieldValueRepository,
                workflow,
                viewerAssignmentService
        );

        when(masterData.insuranceType("HEALTH"))
                .thenReturn(Optional.of(new InsuranceTypeDef(
                        "HEALTH",
                        "Health Insurance",
                        "",
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        null,
                        true,
                        1
                )));
    }

    private GenericSubmissionService.Submission publicSubmission() {

        GenericSubmissionService.Applicant applicant =
                new GenericSubmissionService.Applicant(
                        "Test Customer",
                        "test@example.com",
                        "9876543210",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                );

        return new GenericSubmissionService.Submission(
                "HEALTH",
                applicant,
                Map.of(),
                "phone-token",
                null
        );
    }

    @Test
    void failedPhoneOtpConsumptionDoesNotCreateCustomerOrRequest() {

        when(otp.getVerifiedPhone("phone-token"))
                .thenReturn("9876543210");

        when(otp.isPhoneVerified("phone-token", "9876543210"))
                .thenReturn(true);

        when(clientMaster.findClientsByMobile("9876543210"))
                .thenReturn(List.of());

        when(otp.getIdentityVerifiedClientId("phone-token"))
                .thenReturn(null);

        when(clientMaster.find(any(ClientMasterService.ClientDetails.class)))
                .thenReturn(Optional.empty());

        when(otp.consumePhoneVerification(
                "phone-token",
                "9876543210"))
                .thenReturn(false);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.submit(null, null, publicSubmission())
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());

        verify(clientMaster, never()).findOrCreateAndApply(
                any(ClientMasterService.ClientDetails.class),
                anyString(),
                anyString(),
                anyBoolean()
        );

        verify(requestRepository, never()).save(any(QuotationRequest.class));

        verify(workflow, never()).process(
                any(),
                any(),
                any(),
                anyBoolean()
        );
    }

    @Test
    void existingCustomerWithoutIdentityAuthorizationIsRejected() {

        Client existingCustomer = mock(Client.class);

        when(otp.getVerifiedPhone("phone-token"))
                .thenReturn("9876543210");

        when(otp.isPhoneVerified("phone-token", "9876543210"))
                .thenReturn(true);

        when(clientMaster.findClientsByMobile("9876543210"))
                .thenReturn(List.of(existingCustomer));

        when(otp.getIdentityVerifiedClientId("phone-token"))
                .thenReturn(null);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.submit(null, null, publicSubmission())
        );

        assertEquals(HttpStatus.FORBIDDEN, exception.getStatusCode());

        verify(otp, never()).consumePhoneVerification(
                anyString(),
                anyString()
        );

        verify(clientMaster, never()).findOrCreateAndApply(
                any(ClientMasterService.ClientDetails.class),
                anyString(),
                anyString(),
                anyBoolean()
        );

        verify(requestRepository, never()).save(any(QuotationRequest.class));

        verify(workflow, never()).process(
                any(),
                any(),
                any(),
                anyBoolean()
        );
    }

    @Test
    void existingCustomerProfileChangesRequireSeparateOtp() {

        Client existingCustomer = new Client();
        existingCustomer.setId(25L);

        when(otp.getVerifiedPhone("phone-token"))
                .thenReturn("9876543210");

        when(otp.isPhoneVerified("phone-token", "9876543210"))
                .thenReturn(true);

        when(clientMaster.findClientsByMobile("9876543210"))
                .thenReturn(List.of(existingCustomer));

        when(otp.getIdentityVerifiedClientId("phone-token"))
                .thenReturn(25L);

        when(clientRepository.findById(25L))
                .thenReturn(Optional.of(existingCustomer));

        when(clientMaster.apply(
                any(Client.class),
                any(ClientMasterService.ClientDetails.class),
                anyString(),
                anyString(),
                org.mockito.ArgumentMatchers.eq(false)))
                .thenReturn(new ClientMasterService.ApplyResult(
                        existingCustomer,
                        List.of(),
                        List.of(),
                        List.of("email")
                ));

        GenericSubmissionService.Result result =
                service.submit(null, null, publicSubmission());

        assertEquals("OTP_REQUIRED", result.status());

        assertEquals(
                List.of("email"),
                result.blockedFields()
        );

        verify(otp, never()).consumePhoneVerification(
                anyString(),
                anyString()
        );

        verify(requestRepository, never()).save(any(QuotationRequest.class));

        verify(workflow, never()).process(
                any(),
                any(),
                any(),
                anyBoolean()
        );
    }
}
