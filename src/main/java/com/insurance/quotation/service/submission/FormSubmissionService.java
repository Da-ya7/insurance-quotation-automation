
package com.insurance.quotation.service.submission;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.insurance.quotation.dto.request.QuotationFormRequest;
import com.insurance.quotation.dto.request.TravellerForm;
import com.insurance.quotation.entity.Client;
import com.insurance.quotation.entity.Quotation;
import com.insurance.quotation.entity.QuotationRequest;
import com.insurance.quotation.entity.QuotationRequestTraveller;
import com.insurance.quotation.entity.RequiredField;
import com.insurance.quotation.entity.enums.FieldSource;
import com.insurance.quotation.entity.enums.RequestStatus;
import com.insurance.quotation.repository.ClientRepository;
import com.insurance.quotation.repository.QuotationRepository;
import com.insurance.quotation.repository.QuotationRequestRepository;
import com.insurance.quotation.repository.QuotationRequestTravellerRepository;
import com.insurance.quotation.service.client.ClientMasterService;
import com.insurance.quotation.service.extraction.ExtractedFieldData;
import com.insurance.quotation.service.extraction.ValueNormalizer;
import com.insurance.quotation.service.master.FormLinkService;
import com.insurance.quotation.service.otp.OtpService;
import com.insurance.quotation.service.quotation.QuotationWorkflowService;
import com.insurance.quotation.service.security.ChatbotPdfAccessService;
import com.insurance.quotation.service.stats.RequestStatusInfo;
import com.insurance.quotation.service.usermanagement.ViewerAssignmentService;
import com.insurance.quotation.service.validation.ValidationService;

@Service
public class FormSubmissionService {

    private static final Logger log =
            LoggerFactory.getLogger(FormSubmissionService.class);

    public record SubmissionResult(
            Long requestId,
            String status,
            String quotationNumber,
            String message,
            List<String> blockedFields,
            Long quotationId,
            String pdfAccessToken,
            LocalDateTime pdfAccessExpiresAt) {

        public SubmissionResult(
                Long requestId,
                String status,
                String quotationNumber,
                String message) {

            this(requestId, status, quotationNumber, message,
                    List.of(), null, null, null);
        }

        public SubmissionResult(
                Long requestId,
                String status,
                String quotationNumber,
                String message,
                List<String> blockedFields) {

            this(requestId, status, quotationNumber, message,
                    blockedFields, null, null, null);
        }
    }

    public record ChatbotPdf(
            byte[] bytes,
            String fileName) {
    }

    private final ClientMasterService clientMasterService;
    private final ClientRepository clientRepository;
    private final QuotationRequestRepository requestRepository;
    private final QuotationRequestTravellerRepository travellerRepository;
    private final QuotationRepository quotationRepository;
    private final QuotationWorkflowService workflow;
    private final FormLinkService formLinks;
    private final OtpService otp;
    private final ValidationService validationService;
    private final ViewerAssignmentService viewerAssignmentService;
    private final ChatbotPdfAccessService chatbotPdfAccessService;

    public FormSubmissionService(
            ClientMasterService clientMasterService,
            ClientRepository clientRepository,
            QuotationRequestRepository requestRepository,
            QuotationRequestTravellerRepository travellerRepository,
            QuotationRepository quotationRepository,
            QuotationWorkflowService workflow,
            FormLinkService formLinks,
            OtpService otp,
            ValidationService validationService,
            ViewerAssignmentService viewerAssignmentService,
            ChatbotPdfAccessService chatbotPdfAccessService) {

        this.clientMasterService = clientMasterService;
        this.clientRepository = clientRepository;
        this.requestRepository = requestRepository;
        this.travellerRepository = travellerRepository;
        this.quotationRepository = quotationRepository;
        this.workflow = workflow;
        this.formLinks = formLinks;
        this.otp = otp;
        this.validationService = validationService;
        this.viewerAssignmentService = viewerAssignmentService;
        this.chatbotPdfAccessService = chatbotPdfAccessService;
    }

    public SubmissionResult submit(QuotationFormRequest form) {
        return submit(form, null);
    }

    public SubmissionResult submitFromChatbot(
            QuotationFormRequest form) {

        return submitInternal(form, null, true);
    }

    public SubmissionResult submit(
            QuotationFormRequest form,
            String token) {

        return submitInternal(form, token, false);
    }

    /**
     * Retrieves a PDF only when its exact quotation ID and token match.
     */
    public ChatbotPdf getChatbotQuotationPdf(
            Long quotationId,
            String accessToken) {

        Long authorizedQuotationId =
                chatbotPdfAccessService.validateAccess(
                        accessToken,
                        quotationId);

        Quotation quotation = quotationRepository
                .findById(authorizedQuotationId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Quotation was not found."));

        String pdfPath = quotation.getPdfPath();

        if (pdfPath == null || pdfPath.isBlank()) {
            throw new IllegalStateException(
                    "The quotation PDF is not available.");
        }

        try {
            Path path = Path.of(pdfPath).normalize();

            if (!Files.isRegularFile(path)
                    || !Files.isReadable(path)) {

                throw new IllegalStateException(
                        "The quotation PDF file is not available.");
            }

            String quotationNumber =
                    quotation.getQuotationNumber();

            String fileName =
                    (quotationNumber == null
                            ? "quotation"
                            : quotationNumber.replaceAll(
                                    "[^a-zA-Z0-9._-]", "_"))
                            + ".pdf";

            byte[] pdfBytes = Files.readAllBytes(path);

            return new ChatbotPdf(pdfBytes, fileName);

        } catch (IOException e) {
            log.error(
                    "Could not read quotation PDF for quotation {}",
                    quotationId,
                    e);

            throw new IllegalStateException(
                    "Could not read the quotation PDF.", e);
        }
    }

    // Deliberately NOT @Transactional as a whole.
    private SubmissionResult submitInternal(
            QuotationFormRequest form,
            String token,
            boolean chatbotRequest) {

        if (form == null || form.getApplicant() == null) {
            throw new IllegalArgumentException(
                    "Applicant details are required.");
        }

        if (form.getTravelStartDate() != null
                && form.getTravelEndDate() != null
                && form.getTravelEndDate().isBefore(
                        form.getTravelStartDate())) {

            throw new IllegalArgumentException(
                    "Travel end date must be on or after the travel start date.");
        }

        if (form.getTravelStartDate() != null
                && form.getTravelStartDate().isBefore(LocalDate.now())) {

            throw new IllegalArgumentException(
                    "Travel start date cannot be in the past.");
        }

        FormLinkService.FormLink link = null;

        if (token != null && !token.isBlank()) {
            link = formLinks.find(token)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "This link is not valid."));

            if (link.isExpired()) {
                throw new IllegalArgumentException(
                        "This link has expired. Please reply to our email to get a new one.");
            }
        }

        TravellerForm applicant = form.getApplicant();

        String submittedPhone = applicant.getPhone();

        if (submittedPhone == null || submittedPhone.isBlank()) {
            throw new IllegalArgumentException(
                    "A phone number is required.");
        }

        boolean otpOk;

        if (link != null) {
            otpOk = otp.isVerified(link.token());
        } else if (chatbotRequest) {
            otpOk = false;
        } else {
            otpOk = otp.isPhoneVerified(
                    form.getVerificationToken(),
                    submittedPhone);
        }

        if (!otpOk && !chatbotRequest) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Please verify your phone number before submitting the form.");
        }

        if (applicant.getEmail() == null
                || applicant.getEmail().isBlank()) {

            throw new IllegalArgumentException(
                    "Email address is required.");
        }

        // Validate every traveller before performing database changes.
        List<TravellerForm> validatedTravellers =
                validateTravellers(form, applicant);

        String email = applicant.getEmail()
                .trim()
                .toLowerCase(Locale.ROOT);

        String phone = digitsOnly(submittedPhone);

        ClientMasterService.ClientDetails details =
                new ClientMasterService.ClientDetails(
                        applicant.getName(),
                        email,
                        phone,
                        applicant.getDateOfBirth(),
                        applicant.getGender(),
                        applicant.getNationality(),
                        applicant.getCountryOfResidence(),
                        applicant.getIdentityCountry(),
                        applicant.getIdentityType(),
                        applicant.getIdentityNumber());

        // Public phone OTP and identity verification do not authorize
        // changes to saved personal details.
        //
        // Personal-link OTP and chatbot behavior remain separate.
        boolean allowPersonalDetailChanges =
                (link != null && otpOk) || chatbotRequest;

        ClientMasterService.ApplyResult applied;

        boolean publicOtpConsumed = false;

        if (link != null && link.clientId() != null) {

            // Preserve the existing personal-link workflow.
            Client linked = clientRepository.findById(link.clientId())
                    .orElseThrow(() -> new IllegalArgumentException(
                            "This link is not valid."));

            applied = clientMasterService.apply(
                    linked,
                    details,
                    "FORM",
                    "CUSTOMER_FORM",
                    allowPersonalDetailChanges);

        } else if (link == null && !chatbotRequest) {

            // Public customer submission.
            // Find every customer record associated with the
            // phone number verified through OTP.
            List<Client> phoneMatches =
                    clientMasterService.findClientsByMobile(
                            submittedPhone);

            // Retrieve the exact customer ID authorized only after
            // successful DOB and identity-last-four verification.
            Long authorizedClientId =
                    otp.getIdentityVerifiedClientId(
                            form.getVerificationToken());

            if (!phoneMatches.isEmpty()) {

                // An existing customer cannot submit using phone OTP
                // alone. Identity verification is mandatory.
                if (authorizedClientId == null) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN,
                            "Unable to verify customer details. Please complete identity verification.");
                }

                Client authorizedClient =
                        clientRepository.findById(authorizedClientId)
                                .orElseThrow(() ->
                                        new ResponseStatusException(
                                                HttpStatus.FORBIDDEN,
                                                "Unable to verify customer details."));

                // Confirm that the authorized customer record belongs
                // to the phone number verified by OTP.
                boolean belongsToVerifiedPhone =
                        phoneMatches.stream()
                                .anyMatch(client ->
                                        client.getId() != null
                                                && client.getId().equals(
                                                        authorizedClient.getId()));

                if (!belongsToVerifiedPhone) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN,
                            "Unable to verify customer details.");
                }

                // Use only the exact identity-verified customer record.
                // Do not permit personal-detail modifications here.
                applied = clientMasterService.apply(
                        authorizedClient,
                        details,
                        "FORM",
                        "CUSTOMER_FORM",
                        false);

            } else {

                // A previously authorized customer must not silently
                // enter the new-customer registration path.
                if (authorizedClientId != null) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN,
                            "Unable to verify customer details.");
                }

                // Prevent an existing customer from bypassing phone
                // matching through an existing email or identity hash.
                if (clientMasterService.find(details).isPresent()) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN,
                            "Unable to verify customer details. Please contact support.");
                }

                // Consume the public phone OTP before creating a new customer.
                if (!otp.consumePhoneVerification(
                        form.getVerificationToken(),
                        submittedPhone)) {
                    throw new ResponseStatusException(
                            HttpStatus.FORBIDDEN,
                            "Please verify your phone number before submitting the form.");
                }
                publicOtpConsumed = true;

                // Only a genuinely new customer can enter this path.
                applied = clientMasterService.findOrCreateAndApply(
                        details,
                        "FORM",
                        "CUSTOMER_FORM",
                        false);
            }

        } else {

            // Preserve chatbot and unlinked personal-form behavior.
            applied = clientMasterService.findOrCreateAndApply(
                    details,
                    chatbotRequest ? "CHATBOT" : "FORM",
                    chatbotRequest ? "CHATBOT_API" : "CUSTOMER_FORM",
                    allowPersonalDetailChanges);
        }

        Client client = applied.client();

        if (applied.hasBlockedChanges()) {
            return new SubmissionResult(
                    null,
                    "OTP_REQUIRED",
                    null,
                    link == null
                            ? "Your details are already saved. Use the personal link from our email to change them."
                            : "To change saved personal details please verify the code sent to your registered phone.",
                    applied.blocked());
        }

        // Existing-customer apply(..., false) is non-mutating.
        // Consume the OTP only after confirming no profile changes are blocked.
        if (link == null && !chatbotRequest && !publicOtpConsumed) {
            if (!otp.consumePhoneVerification(
                    form.getVerificationToken(),
                    submittedPhone)) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "Please verify your phone number before submitting the form.");
            }
            publicOtpConsumed = true;
        }

        QuotationRequest request =
                link != null && link.requestId() != null
                        ? requestRepository.findById(link.requestId()).orElse(null)
                        : null;

        boolean reused = request != null;

        if (request == null) {
            request = new QuotationRequest();
            request.setClient(client);
            request.setCreatedAt(LocalDateTime.now());
            viewerAssignmentService.assignViewer(request);
        }

        request.setPolicyType("TRAVEL");
        request.setPurposeOfTravel(
                trimToNull(form.getPurposeOfTravel()));
        request.setStatus(RequestStatus.EMAIL_RECEIVED);
        request.setUpdatedAt(LocalDateTime.now());

        request = requestRepository.save(request);

        if (link != null && link.requestId() == null) {
            formLinks.attachRequest(link.id(), request.getId());
        }

        boolean hadQuotation = quotationRepository
                .findFirstByQuotationRequestIdOrderByVersionNoDesc(
                        request.getId())
                .isPresent();

        if (reused) {
            travellerRepository.deleteByQuotationRequestId(
                    request.getId());
        }

        List<TravellerForm> all = validatedTravellers;

        int number = 1;

        for (TravellerForm t : all) {
            if (t == null) {
                throw new IllegalArgumentException(
                        "Traveller details cannot be empty.");
            }

            QuotationRequestTraveller row =
                    new QuotationRequestTraveller();

            row.setQuotationRequest(request);
            row.setTravellerNumber(number++);

            String travellerName = trimToNull(t.getName());

            if (travellerName == null) {
                throw new IllegalArgumentException(
                        "Traveller name is required.");
            }

            row.setName(travellerName);
            row.setDateOfBirth(t.getDateOfBirth());
            row.setAgeAtSubmission(null);

            if (t.getDateOfBirth() != null) {
                row.setAgeAtSubmission(
                        Period.between(
                                t.getDateOfBirth(),
                                LocalDate.now()).getYears());
            }

            row.setPassportNumber(
                    trimToNull(t.getPassportNumber()));
            row.setGender(trimToNull(t.getGender()));
            row.setNationality(trimToNull(t.getNationality()));
            row.setCountryOfResidence(
                    trimToNull(t.getCountryOfResidence()));

            String travellerEmail = trimToNull(t.getEmail());

            if (travellerEmail == null) {
                throw new IllegalArgumentException(
                        "Traveller email is required.");
            }

            row.setEmail(
                    travellerEmail.toLowerCase(Locale.ROOT));

            String travellerPhone = trimToNull(t.getPhone());

            if (travellerPhone == null) {
                throw new IllegalArgumentException(
                        "Traveller phone is required.");
            }

            String cleanedPhone = digitsOnly(travellerPhone);

            if (cleanedPhone.isBlank()) {
                throw new IllegalArgumentException(
                        "A valid traveller phone number is required.");
            }

            row.setPhone(cleanedPhone);

            row.setPreExistingMedicalConditions(
                    trimToNull(t.getPreExistingMedicalConditions()));

            row.setCreatedAt(LocalDateTime.now());

            travellerRepository.save(row);
        }

        List<RequiredField> configuredFields =
                validationService.getApplicableFields("TRAVEL");

        Map<String, String> submittedFields =
                form.getFields() == null
                        ? Map.of()
                        : form.getFields();

        List<ExtractedFieldData> fields = new ArrayList<>();

        for (RequiredField requiredField : configuredFields) {
            String fieldName = requiredField.getFieldName();

            String value = getConfiguredFieldValue(
                    fieldName,
                    form,
                    applicant,
                    client,
                    submittedFields);

            String normalizedValue = isBlank(value)
                    ? null
                    : ValueNormalizer.normalize(
                            value,
                            requiredField.getDataType());

            fields.add(new ExtractedFieldData(
                    fieldName,
                    normalizedValue,
                    requiredField.getDataType(),
                    FieldSource.MANUAL_ENTRY,
                    1.0,
                    isBlank(value)));
        }

        try {
            QuotationWorkflowService.Outcome outcome =
                    workflow.process(
                            request,
                            client,
                            fields,
                            hadQuotation,
                            !chatbotRequest);


            Long id = request.getId();

            if (link != null
                    && outcome.result()
                    == QuotationWorkflowService.Result.QUOTATION_SENT) {
                formLinks.markUsed(link.id());
            }

            QuotationWorkflowService.Result workflowResult =
                    outcome.result();

            if (workflowResult
                    == QuotationWorkflowService.Result.QUOTATION_SENT) {

                String quotationNumber =
                        outcome.quotation() == null
                                ? null
                                : outcome.quotation().getQuotationNumber();

                return new SubmissionResult(
                        id,
                        "QUOTATION_SENT",
                        quotationNumber,
                        "Your quotation "
                                + quotationNumber
                                + " has been emailed to "
                                + client.getEmail() + ".");

            } else if (workflowResult
                    == QuotationWorkflowService.Result.QUOTATION_GENERATED) {

                Quotation quotation = outcome.quotation();

                if (quotation == null || quotation.getId() == null) {
                    throw new IllegalStateException(
                            "Generated quotation ID is not available.");
                }

                String quotationNumber =
                        quotation.getQuotationNumber();

                if (chatbotRequest) {
                    // Generate exactly one token and return that same token.
                    ChatbotPdfAccessService.IssuedPdfAccess issued =
                            chatbotPdfAccessService.issueAccess(quotation);

                    return new SubmissionResult(
                            id,
                            "QUOTATION_GENERATED",
                            quotationNumber,
                            "Your quotation "
                                    + quotationNumber
                                    + " has been generated and is available through the chatbot API.",
                            List.of(),
                            quotation.getId(),
                            issued.token(),
                            issued.expiresAt());
                }

                return new SubmissionResult(
                        id,
                        "QUOTATION_GENERATED",
                        quotationNumber,
                        "Your quotation "
                                + quotationNumber
                                + " has been generated.");

            } else if (workflowResult
                    == QuotationWorkflowService.Result.MISSING_INFORMATION) {

                List<String> allMissing =
                        new ArrayList<>(outcome.missingFields());

                allMissing.addAll(outcome.invalidFields());

                return new SubmissionResult(
                        id,
                        "MISSING_INFORMATION",
                        null,
                        "We still need a few details: "
                                + String.join(", ", allMissing) + ".");

            } else if (workflowResult
                    == QuotationWorkflowService.Result.EMAIL_SEND_FAILED) {

                String quotationNumber =
                        outcome.quotation() == null
                                ? null
                                : outcome.quotation().getQuotationNumber();

                return new SubmissionResult(
                        id,
                        "EMAIL_SEND_FAILED",
                        quotationNumber,
                        "Your quotation was created but the email could not be sent. Our team will send it to you.");

            } else if (workflowResult
                    == QuotationWorkflowService.Result.QUOTATION_GENERATION_FAILED) {

                return new SubmissionResult(
                        id,
                        "QUOTATION_GENERATION_FAILED",
                        null,
                        "We received your request but could not create the quotation yet. Our team will contact you.");
            }

            throw new IllegalStateException(
                    "Unexpected quotation workflow result: "
                            + workflowResult);

        } catch (Exception e) {
            log.error(
                    "Quotation processing failed for request {}",
                    request.getId(),
                    e);

            request.setStatus(RequestStatus.MANUAL_REVIEW_REQUIRED);
            request.setUpdatedAt(LocalDateTime.now());
            requestRepository.save(request);


            return new SubmissionResult(
                    request.getId(),
                    request.getStatus().name(),
                    null,
                    "We received your request and our team will review it. Status: "
                            + RequestStatusInfo.label(request.getStatus()) + ".");
        }
    }

    private String getConfiguredFieldValue(
            String fieldName,
            QuotationFormRequest form,
            TravellerForm applicant,
            Client client,
            Map<String, String> submittedFields) {

        String standardValue = switch (fieldName) {
            case "name" -> client.getName();
            case "email" -> client.getEmail();
            case "phone" -> client.getPhone();
            case "dateOfBirth" ->
                    applicant.getDateOfBirth() == null
                            ? null
                            : applicant.getDateOfBirth().toString();
            case "age" ->
                    applicant.getDateOfBirth() == null
                            ? null
                            : String.valueOf(
                                    Period.between(
                                            applicant.getDateOfBirth(),
                                            LocalDate.now()).getYears());
            case "gender" -> applicant.getGender();
            case "nationality" -> applicant.getNationality();
            case "countryOfResidence" ->
                    applicant.getCountryOfResidence();
            case "identityCountry" -> applicant.getIdentityCountry();
            case "identityType" -> applicant.getIdentityType();
            case "identityNumber" -> applicant.getIdentityNumber();
            case "passportCountry" -> applicant.getPassportCountry();
            case "passportNumber" -> applicant.getPassportNumber();
            case "originCountry", "departureCountry" ->
                    form.getDepartureCountry();
            case "destinationCountry" ->
                    form.getDestinationCountry();
            case "travelStartDate" ->
                    form.getTravelStartDate() == null
                            ? null
                            : form.getTravelStartDate().toString();
            case "travelEndDate" ->
                    form.getTravelEndDate() == null
                            ? null
                            : form.getTravelEndDate().toString();
            case "travellers" ->
                    form.getTravellers() == null
                            ? null
                            : String.valueOf(form.getTravellers());
            case "purposeOfTravel" -> form.getPurposeOfTravel();
            case "policyType" -> "TRAVEL";
            default -> null;
        };

        if ("identityNumber".equals(fieldName)) {
            return standardValue;
        }

        return firstNonBlank(
                standardValue,
                submittedFields.get(fieldName));
    }

    private List<TravellerForm> validateTravellers(
            QuotationFormRequest form,
            TravellerForm applicant) {

        List<TravellerForm> travellers = new ArrayList<>();
        travellers.add(applicant);

        if (form.getAdditionalTravellers() != null) {
            travellers.addAll(form.getAdditionalTravellers());
        }

        for (TravellerForm traveller : travellers) {
            if (traveller == null) {
                throw new IllegalArgumentException(
                        "Traveller details cannot be empty.");
            }

            if (trimToNull(traveller.getName()) == null) {
                throw new IllegalArgumentException(
                        "Traveller name is required.");
            }

            if (trimToNull(traveller.getEmail()) == null) {
                throw new IllegalArgumentException(
                        "Traveller email is required.");
            }

            String phone = trimToNull(traveller.getPhone());

            if (phone == null || digitsOnly(phone).isBlank()) {
                throw new IllegalArgumentException(
                        "A valid traveller phone number is required.");
            }
        }

        return travellers;
    }


    private String digitsOnly(String value) {
        return value == null
                ? ""
                : value.replaceAll("[^0-9]", "");
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
