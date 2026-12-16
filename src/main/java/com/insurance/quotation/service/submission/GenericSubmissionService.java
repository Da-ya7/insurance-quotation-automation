

package com.insurance.quotation.service.submission;
 
import java.time.LocalDate;

import java.time.LocalDateTime;

import java.util.ArrayList;

import java.util.HashMap;

import java.util.List;

import java.util.Locale;

import java.util.Map;

import java.util.Optional;
 
import org.springframework.http.HttpStatus;

import org.springframework.stereotype.Service;

import org.springframework.web.server.ResponseStatusException;
 
import com.insurance.quotation.entity.Client;

import com.insurance.quotation.entity.QuotationRequest;

import com.insurance.quotation.entity.RequestFieldValue;

import com.insurance.quotation.entity.RequiredField;

import com.insurance.quotation.entity.enums.FieldSource;

import com.insurance.quotation.entity.enums.RequestStatus;

import com.insurance.quotation.repository.ClientRepository;

import com.insurance.quotation.repository.QuotationRepository;

import com.insurance.quotation.repository.QuotationRequestRepository;

import com.insurance.quotation.repository.RequestFieldValueRepository;

import com.insurance.quotation.repository.RequiredFieldRepository;

import com.insurance.quotation.service.client.ClientMasterService;

import com.insurance.quotation.service.extraction.ExtractedFieldData;

import com.insurance.quotation.service.extraction.ValueNormalizer;

import com.insurance.quotation.service.master.FormLinkService;

import com.insurance.quotation.service.master.InsuranceTypeDef;

import com.insurance.quotation.service.master.MasterDataService;

import com.insurance.quotation.service.otp.OtpService;

import com.insurance.quotation.service.quotation.QuotationWorkflowService;

import com.insurance.quotation.service.stats.RequestStatusInfo;

import com.insurance.quotation.service.usermanagement.ViewerAssignmentService;

import com.insurance.quotation.service.validation.ValidationService;
 
@Service

public class GenericSubmissionService {
 
    private static final int MAX_DYNAMIC_FIELDS = 50;

    private static final int MAX_FIELD_NAME_LENGTH = 100;

    private static final int MAX_FIELD_VALUE_LENGTH = 2000;
 
    public record Applicant(

            String name,

            String email,

            String phone,

            LocalDate dateOfBirth,

            String gender,

            String nationality,

            String countryOfResidence,

            String identityCountry,

            String identityType,

            String identityNumber) {

    }
 
    public record Submission(

            String insuranceType,

            Applicant applicant,

            Map<String, String> fields,

            String verificationToken,

            String profileEditVerificationToken) {
 
        public Submission(

                String insuranceType,

                Applicant applicant,

                Map<String, String> fields) {

            this(insuranceType, applicant, fields, null, null);

        }
 
        public Submission(

                String insuranceType,

                Applicant applicant,

                Map<String, String> fields,

                String verificationToken) {

            this(insuranceType, applicant, fields, verificationToken, null);

        }

    }
 
    public record Result(

            Long requestId,

            String status,

            String statusLabel,

            String quotationNumber,

            String message,

            List<String> missingFields,

            List<String> blockedFields) {

    }
 
    public static final List<String> APPLICANT_FIELDS = List.of(

            "name",

            "email",

            "phone",

            "policyType",

            "dateOfBirth",

            "identityType",

            "identityNumber",

            "identityCountry",

            "gender",

            "nationality",

            "countryOfResidence"

    );
 
    private final FormLinkService formLinks;

    private final OtpService otp;

    private final MasterDataService masterData;

    private final ClientMasterService clientMaster;

    private final ClientRepository clientRepository;

    private final QuotationRequestRepository requestRepository;

    private final QuotationRepository quotationRepository;

    private final RequiredFieldRepository requiredFieldRepository;

    private final RequestFieldValueRepository fieldValueRepository;

    private final QuotationWorkflowService workflow;

    private final ViewerAssignmentService viewerAssignmentService;
 
    public GenericSubmissionService(

            FormLinkService formLinks,

            OtpService otp,

            MasterDataService masterData,

            ClientMasterService clientMaster,

            ClientRepository clientRepository,

            QuotationRequestRepository requestRepository,

            QuotationRepository quotationRepository,

            RequiredFieldRepository requiredFieldRepository,

            RequestFieldValueRepository fieldValueRepository,

            QuotationWorkflowService workflow,

            ViewerAssignmentService viewerAssignmentService) {
 
        this.formLinks = formLinks;

        this.otp = otp;

        this.masterData = masterData;

        this.clientMaster = clientMaster;

        this.clientRepository = clientRepository;

        this.requestRepository = requestRepository;

        this.quotationRepository = quotationRepository;

        this.requiredFieldRepository = requiredFieldRepository;

        this.fieldValueRepository = fieldValueRepository;

        this.workflow = workflow;

        this.viewerAssignmentService = viewerAssignmentService;

    }
 
    public Result submit(String token, String pathType, Submission body) {
 
        if (body == null || body.applicant() == null) {

            throw new IllegalArgumentException(

                    "Applicant details are required.");

        }
 
        // Validate dynamic fields before performing any business operations.

        validateDynamicFields(body.fields());
 
        FormLinkService.FormLink link = null;
 
        if (token != null && !token.isBlank()) {
 
            link = formLinks.find(token)

                    .orElseThrow(() -> new IllegalArgumentException(

                            "This link is not valid."));
 
            if (link.isExpired()) {

                throw new IllegalArgumentException(

                        "This link has expired. Please reply to our email to get a new one.");

            }
 
            // Reject a previously consumed form link.

            if (link.usedAt() != null) {

                throw new ResponseStatusException(

                        HttpStatus.CONFLICT,

                        "This form link has already been used. Please reply to our email if you need to make changes.");

            }

        }
 
        Applicant a = body.applicant();
 
        /*

         * Existing customer:

         * Preserve saved PERSONAL details when submitted fields are blank.

         *

         * Identity document details are deliberately NOT copied here.

         * They must remain separate from personal-details autofill.

         */

        if (link != null && link.clientId() != null) {
 
            Client known = clientRepository.findById(link.clientId())

                    .orElse(null);
 
            if (known != null) {
 
                a = new Applicant(

                        firstNonBlank(a.name(), known.getName()),

                        firstNonBlank(a.email(), known.getEmail()),

                        firstNonBlank(a.phone(), known.getPhone()),

                        a.dateOfBirth() != null

                                ? a.dateOfBirth()

                                : known.getDateOfBirth(),

                        firstNonBlank(a.gender(), known.getGender()),

                        firstNonBlank(a.nationality(), known.getNationality()),

                        firstNonBlank(

                                a.countryOfResidence(),

                                known.getCountryOfResidence()),

                        // Do not autofill identity details.

                        a.identityCountry(),

                        a.identityType(),

                        a.identityNumber()

                );

            }

        }
 
        if (isBlank(a.name()) || isBlank(a.email())) {

            throw new IllegalArgumentException(

                    "Name and email are required.");

        }
 
        if (isBlank(a.phone())) {

            throw new IllegalArgumentException(

                    "Phone number is required.");

        }
 
        String type = firstNonBlank(

                body.insuranceType(),

                pathType,

                link == null ? null : link.insuranceType());
 
        InsuranceTypeDef def = masterData.insuranceType(type)

                .filter(InsuranceTypeDef::active)

                .orElseThrow(() -> new IllegalArgumentException(

                        "Please choose a valid insurance type."));
 
        if ("TRAVEL".equals(def.code())) {

            throw new IllegalArgumentException(

                    "Travel insurance uses the travel quotation form.");

        }
 
        String originalVerifiedPhone = link == null

                ? otp.getVerifiedPhone(body.verificationToken())

                : null;
 
        // ============================================================

        // 1. OTP VERIFICATION

        // ============================================================
 
        if (link != null) {
 
            if (!otp.isVerified(link.token())) {

                throw new ResponseStatusException(

                        HttpStatus.FORBIDDEN,

                        "Please verify your phone number before submitting.");

            }
 
        } else {
 
            if (originalVerifiedPhone == null

                    || !otp.isPhoneVerified(

                            body.verificationToken(),

                            originalVerifiedPhone)) {
 
                throw new ResponseStatusException(

                        HttpStatus.FORBIDDEN,

                        "Your phone verification has expired. Please verify again.");

            }

        }
 
        // ============================================================

        // 2. ATOMIC FORM-LINK PROCESSING CLAIM

        // ============================================================
 
        boolean linkClaimed = false;
 
        if (link != null) {
 
            boolean claimed = formLinks.claimForProcessing(link.id());
 
            if (!claimed) {

                throw new ResponseStatusException(

                        HttpStatus.CONFLICT,

                        "This form link is already being processed or has already been used. Please try again later.");

            }
 
            linkClaimed = true;

        }
 
        /*

         * All operations after acquiring the claim are protected.

         *

         * The finally block releases the claim on every exit unless

         * markUsed() has already consumed the link.

         */

        try {
 
            // ========================================================

            // 3. PROFILE EDIT OTP

            // ========================================================
 
            boolean profileEditOtpOk;
 
            if (link != null) {
 
                profileEditOtpOk = otp.isVerified(link.token());
 
            } else {
 
                profileEditOtpOk =

                        originalVerifiedPhone != null
&& otp.isPhoneVerified(

                                body.profileEditVerificationToken(),

                                originalVerifiedPhone);

            }
 
            // ========================================================

            // 4. CLIENT DETAILS

            // ========================================================
 
            ClientMasterService.ClientDetails details =

                    new ClientMasterService.ClientDetails(

                            a.name(),

                            a.email().trim().toLowerCase(Locale.ROOT),

                            digits(a.phone()),

                            a.dateOfBirth(),

                            a.gender(),

                            a.nationality(),

                            a.countryOfResidence(),

                            a.identityCountry(),

                            a.identityType(),

                            a.identityNumber()

                    );
 
            ClientMasterService.ApplyResult applied;
 
            // Tracks whether the phone OTP has already been consumed.

            boolean phoneOtpConsumed = false;
 
            if (link != null && link.clientId() != null) {
 
                Client linked = clientRepository.findById(link.clientId())

                        .orElseThrow(() -> new IllegalArgumentException(

                                "This link is not valid."));
 
                applied = clientMaster.apply(

                        linked,

                        details,

                        "FORM",

                        "CUSTOMER_FORM",

                        profileEditOtpOk

                );
 
            } else if (link == null) {
 
                /*

                 * Find existing customers using the verified phone number.

                 * Do not scan the ClientRepository directly.

                 */

                List<Client> phoneMatches =

                        clientMaster.findClientsByMobile(originalVerifiedPhone);
 
                if (phoneMatches.size() > 1) {
 
                    throw new ResponseStatusException(

                            HttpStatus.CONFLICT,

                            "Multiple customer records use this verified phone number. Please contact our team.");

                }
 
                if (phoneMatches.size() == 1) {
 
                    Client existing = phoneMatches.get(0);
 
                    /*

                     * The phone OTP must also authorize access to this

                     * customer's identity before the profile is updated.

                     */

                    Long identityVerifiedClientId =

                            otp.getIdentityVerifiedClientId(

                                    body.verificationToken());
 
                    if (identityVerifiedClientId == null

                            || existing.getId() == null

                            || !identityVerifiedClientId.equals(existing.getId())) {
 
                        throw new ResponseStatusException(

                                HttpStatus.FORBIDDEN,

                                "Additional identity verification is required to access this customer profile.");

                    }
 
                    applied = clientMaster.apply(

                            existing,

                            details,

                            "FORM",

                            "CUSTOMER_FORM",

                            profileEditOtpOk

                    );
 
                } else {
 
                    /*

                     * Consume the phone OTP BEFORE creating a new customer.

                     * If consumption fails, no customer is created.

                     */

                    boolean consumed = otp.consumePhoneVerification(

                            body.verificationToken(),

                            originalVerifiedPhone

                    );
 
                    if (!consumed) {

                        throw new ResponseStatusException(

                                HttpStatus.FORBIDDEN,

                                "Your phone verification has expired. Please verify again.");

                    }
 
                    phoneOtpConsumed = true;
 
                    applied = clientMaster.findOrCreateAndApply(

                            details,

                            "FORM",

                            "CUSTOMER_FORM",

                            false

                    );

                }
 
            } else {
 
                applied = clientMaster.findOrCreateAndApply(

                        details,

                        "FORM",

                        "CUSTOMER_FORM",

                        profileEditOtpOk

                );

            }
 
            Client client = applied.client();
 
            if (applied.hasBlockedChanges()) {
 
                return new Result(

                        null,

                        "OTP_REQUIRED",

                        "Additional verification required",

                        null,

                        "Some saved customer details have changed. Please verify the OTP sent to your registered phone number to authorize these changes.",

                        List.of(),

                        applied.blocked()

                );

            }
 
            /*

             * For an existing customer, consume the phone OTP only after

             * identity authorization and profile-change checks succeed.

             *

             * New customers have already consumed it before creation.

             */

            if (link == null && !phoneOtpConsumed) {
 
                boolean consumed = otp.consumePhoneVerification(

                        body.verificationToken(),

                        originalVerifiedPhone

                );
 
                if (!consumed) {

                    throw new ResponseStatusException(

                            HttpStatus.FORBIDDEN,

                            "Your phone verification has expired. Please verify again.");

                }
 
                phoneOtpConsumed = true;

            }
 
            // Consume the separate edit token only after changes are accepted.

            if (link == null
&& body.profileEditVerificationToken() != null
&& !body.profileEditVerificationToken().isBlank()) {
 
                otp.consumePhoneVerification(

                        body.profileEditVerificationToken(),

                        originalVerifiedPhone

                );

            }
 
            // ========================================================

            // 5. QUOTATION REQUEST

            // ========================================================
 
            QuotationRequest request =

                    link != null && link.requestId() != null

                            ? requestRepository.findById(link.requestId()).orElse(null)

                            : null;
 
            boolean isNewRequest = request == null;
 
            if (isNewRequest) {
 
                request = new QuotationRequest();

                request.setClient(client);

                request.setCreatedAt(LocalDateTime.now());

                request.setStatus(RequestStatus.EMAIL_RECEIVED);
 
                // Assign only newly created requests to the least-loaded Viewer.

                viewerAssignmentService.assignViewer(request);

            }
 
            request.setPolicyType(def.code());

            request.setUpdatedAt(LocalDateTime.now());
 
            request = requestRepository.save(request);
 
            if (link != null && link.requestId() == null) {

                formLinks.attachRequest(link.id(), request.getId());

            }
 
            boolean hadQuotation = quotationRepository

                    .findFirstByQuotationRequestIdOrderByVersionNoDesc(

                            request.getId())

                    .isPresent();
 
            // ========================================================

            // 6. REQUIRED FIELDS

            // ========================================================
 
            List<RequiredField> forType = requiredFieldRepository

                    .findByIsActiveTrueOrderBySortOrderAscIdAsc()

                    .stream()

                    .filter(f -> ValidationService.appliesTo(f, def.code()))

                    .toList();
 
            Map<String, String> saved = new HashMap<>();
 
            for (RequestFieldValue v :

                    fieldValueRepository.findByQuotationRequestId(request.getId())) {
 
                if (v.getRequiredField() != null) {
 
                    saved.put(

                            v.getRequiredField().getFieldName(),

                            v.getFieldValue()

                    );

                }

            }
 
            Map<String, String> given =

                    body.fields() == null ? Map.of() : body.fields();
 
            List<ExtractedFieldData> fields = new ArrayList<>();
 
            for (RequiredField rf : forType) {
 
                String n = rf.getFieldName();
 
                String value = switch (n) {
 
                    case "name" -> client.getName();
 
                    case "email" -> client.getEmail();
 
                    case "phone" -> client.getPhone();
 
                    case "dateOfBirth" ->

                            client.getDateOfBirth() == null

                                    ? null

                                    : client.getDateOfBirth().toString();
 
                    case "gender" -> client.getGender();
 
                    case "nationality" -> client.getNationality();
 
                    case "countryOfResidence" ->

                            client.getCountryOfResidence();
 
                    case "policyType" -> def.code();
 
                    // Identity details are not copied into quotation fields.

                    case "identityType",

                         "identityNumber",

                         "identityCountry" -> null;
 
                    default -> firstNonBlank(

                            given.get(n),

                            saved.get(n)

                    );

                };
 
                fields.add(new ExtractedFieldData(

                        n,

                        value == null

                                ? null

                                : ValueNormalizer.normalize(

                                        value,

                                        rf.getDataType()),

                        rf.getDataType(),

                        FieldSource.MANUAL_ENTRY,

                        1.0,

                        isBlank(value)

                ));

            }
 
            // ========================================================

            // 7. QUOTATION WORKFLOW

            // ========================================================
 
            // Keep the existing workflow call:

            // generic submissions send the quotation email as before.

            QuotationWorkflowService.Outcome outcome =

                    workflow.process(request, client, fields, hadQuotation);
 
            // Consume the form link only after the quotation email is sent.

            if (link != null
&& outcome.result()

                    == QuotationWorkflowService.Result.QUOTATION_SENT) {
 
                formLinks.markUsed(link.id());

            }
 
            Long id = request.getId();

            String label = RequestStatusInfo.label(request.getStatus());
 
            return switch (outcome.result()) {
 
                case QUOTATION_SENT ->

                        new Result(

                                id,

                                "QUOTATION_SENT",

                                label,

                                outcome.quotation() == null

                                        ? null

                                        : outcome.quotation().getQuotationNumber(),

                                "Your quotation "

                                        + outcome.quotation().getQuotationNumber()

                                        + " has been emailed to "

                                        + client.getEmail() + ".",

                                List.of(),

                                List.of()

                        );
 
                case QUOTATION_GENERATED ->

                        new Result(

                                id,

                                "QUOTATION_GENERATED",

                                label,

                                outcome.quotation() == null

                                        ? null

                                        : outcome.quotation().getQuotationNumber(),

                                "Your quotation has been generated.",

                                List.of(),

                                List.of()

                        );
 
                case MISSING_INFORMATION -> {
 
                    List<String> all =

                            new ArrayList<>(outcome.missingFields());
 
                    all.addAll(outcome.invalidFields());
 
                    yield new Result(

                            id,

                            "MISSING_INFORMATION",

                            label,

                            null,

                            "We still need a few details: "

                                    + String.join(", ", all) + ".",

                            all,

                            List.of()

                    );

                }
 
                case EMAIL_SEND_FAILED ->

                        new Result(

                                id,

                                "EMAIL_SEND_FAILED",

                                label,

                                outcome.quotation() == null

                                        ? null

                                        : outcome.quotation().getQuotationNumber(),

                                "Your quotation was created but the email could not be sent. Our team will send it to you.",

                                List.of(),

                                List.of()

                        );
 
                case QUOTATION_GENERATION_FAILED ->

                        new Result(

                                id,

                                "QUOTATION_GENERATION_FAILED",

                                label,

                                null,

                                "We received your request but could not create the quotation yet. Our team will contact you.",

                                List.of(),

                                List.of()

                        );

            };
 
        } finally {
 
            // If markUsed() succeeded, processing_at is already NULL.

            // Otherwise release the claim so the customer can retry.

            if (linkClaimed && link != null) {

                formLinks.releaseProcessingClaim(link.id());

            }

        }

    }
 
    private void validateDynamicFields(Map<String, String> fields) {
 
        if (fields == null) {

            return;

        }
 
        if (fields.size() > MAX_DYNAMIC_FIELDS) {

            throw new ResponseStatusException(

                    HttpStatus.BAD_REQUEST,

                    "Maximum " + MAX_DYNAMIC_FIELDS

                            + " dynamic fields are allowed.");

        }
 
        for (Map.Entry<String, String> entry : fields.entrySet()) {
 
            String fieldName = entry.getKey();

            String fieldValue = entry.getValue();
 
            if (fieldName == null || fieldName.isBlank()) {

                throw new ResponseStatusException(

                        HttpStatus.BAD_REQUEST,

                        "Dynamic field names cannot be empty.");

            }
 
            if (fieldName.length() > MAX_FIELD_NAME_LENGTH) {

                throw new ResponseStatusException(

                        HttpStatus.BAD_REQUEST,

                        "Dynamic field names cannot exceed "

                                + MAX_FIELD_NAME_LENGTH + " characters.");

            }
 
            if (fieldValue == null) {

                throw new ResponseStatusException(

                        HttpStatus.BAD_REQUEST,

                        "Dynamic field values cannot be null.");

            }
 
            if (fieldValue.length() > MAX_FIELD_VALUE_LENGTH) {

                throw new ResponseStatusException(

                        HttpStatus.BAD_REQUEST,

                        "Dynamic field values cannot exceed "

                                + MAX_FIELD_VALUE_LENGTH + " characters.");

            }

        }

    }
 
    public Optional<Client> clientOf(FormLinkService.FormLink link) {
 
        return link.clientId() == null

                ? Optional.empty()

                : clientRepository.findById(link.clientId());

    }
 
    private static String digits(String value) {
 
        return value == null

                ? ""

                : value.replaceAll("\\D", "");

    }
 
    private static boolean isBlank(String value) {

        return value == null || value.isBlank();

    }
 
    private static String firstNonBlank(String... values) {
 
        for (String value : values) {
 
            if (!isBlank(value)) {

                return value.trim();

            }

        }
 
        return null;

    }

}

 