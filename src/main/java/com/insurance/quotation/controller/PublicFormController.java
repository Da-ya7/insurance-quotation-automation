
package com.insurance.quotation.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.insurance.quotation.entity.Client;
import com.insurance.quotation.entity.MissingField;
import com.insurance.quotation.entity.RequestFieldValue;
import com.insurance.quotation.entity.RequiredField;
import com.insurance.quotation.repository.ClientRepository;
import com.insurance.quotation.repository.MissingFieldRepository;
import com.insurance.quotation.repository.RequestFieldValueRepository;
import com.insurance.quotation.repository.RequiredFieldRepository;
import com.insurance.quotation.service.client.IdentityProtectionService;
import com.insurance.quotation.service.master.FormLinkService;
import com.insurance.quotation.service.master.InsuranceTypeDef;
import com.insurance.quotation.service.master.MasterDataService;
import com.insurance.quotation.service.otp.OtpService;
import com.insurance.quotation.service.submission.GenericSubmissionService;
import com.insurance.quotation.service.validation.ValidationService;

/** Everything the public (no login) forms need. */
@RestController
@RequestMapping("/api/public")
public class PublicFormController {

    private static final Logger log =
            LoggerFactory.getLogger(PublicFormController.class);

    private static final String IDENTITY_FAILURE_MESSAGE =
            "We could not verify your details. Please check them and try again.";

    private final MasterDataService masterData;
    private final FormLinkService formLinks;
    private final OtpService otp;
    private final GenericSubmissionService submissions;
    private final RequiredFieldRepository requiredFieldRepository;
    private final RequestFieldValueRepository fieldValueRepository;
    private final MissingFieldRepository missingFieldRepository;
    private final ClientRepository clientRepository;

    public PublicFormController(
            MasterDataService masterData,
            FormLinkService formLinks,
            OtpService otp,
            GenericSubmissionService submissions,
            RequiredFieldRepository requiredFieldRepository,
            RequestFieldValueRepository fieldValueRepository,
            MissingFieldRepository missingFieldRepository,
            ClientRepository clientRepository) {

        this.masterData = masterData;
        this.formLinks = formLinks;
        this.otp = otp;
        this.submissions = submissions;
        this.requiredFieldRepository = requiredFieldRepository;
        this.fieldValueRepository = fieldValueRepository;
        this.missingFieldRepository = missingFieldRepository;
        this.clientRepository = clientRepository;
    }

    // ---------------- request records ----------------

    public record TypeOption(String code, String label) {
    }

    public record CountryOption(String code, String name, String callingCode) {
    }

    public record IdentityOption(String code, String label, String example) {
    }

    public record NewCustomerOtpSendRequest(String phone) {
    }

    public record NewCustomerOtpVerifyRequest(String challengeId, String code) {
    }

    public record ExistingCustomerIdentityVerifyRequest(
            String verificationToken,
            LocalDate dateOfBirth,
            String identityLast4) {
    }

    public record FormField(
            String fieldName,
            String displayLabel,
            String dataType,
            String section,
            boolean isMandatory,
            String validationRegex,
            String helpText,
            int sortOrder) {
    }

    public record FormDefinition(
            String insuranceType,
            String label,
            List<FormField> fields) {
    }

    // ---------------- master data for dropdowns ----------------

    @GetMapping("/master/insurance-types")
    public List<TypeOption> insuranceTypes() {

        return masterData.insuranceTypes(true).stream()
                .map(t -> new TypeOption(t.code(), t.label()))
                .toList();
    }

    @GetMapping("/master/countries")
    public List<CountryOption> countries() {

        return masterData.countries(true).stream()
                .map(c -> new CountryOption(
                        c.code(),
                        c.name(),
                        c.callingCode()))
                .toList();
    }

    @GetMapping("/master/identity-types")
    public List<IdentityOption> identityTypes(
            @RequestParam(required = false) String country) {

        return masterData.identityTypesForCountry(country, true).stream()
                .map(t -> new IdentityOption(
                        t.code(),
                        t.label(),
                        t.example()))
                .toList();
    }

    // ---------------- dynamic form definition ----------------

    @GetMapping("/forms/{type}")
    public FormDefinition form(@PathVariable String type) {

        InsuranceTypeDef def = masterData.insuranceType(type)
                .filter(InsuranceTypeDef::active)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Unknown insurance type"));

        boolean isTravel = "TRAVEL".equalsIgnoreCase(def.code());

        List<RequiredField> applicableFields = requiredFieldRepository
                .findByIsActiveTrueOrderBySortOrderAscIdAsc()
                .stream()
                .filter(f -> ValidationService.appliesTo(f, def.code()))
                .filter(f -> {
                    if (isTravel) {
                        return !"policyType".equalsIgnoreCase(f.getFieldName());
                    }

                    return !GenericSubmissionService.APPLICANT_FIELDS
                            .contains(f.getFieldName());
                })
                .toList();

        if (isTravel) {

            Map<String, RequiredField> selectedFields =
                    new LinkedHashMap<>();

            for (RequiredField field : applicableFields) {

                String key = field.getFieldName()
                        .trim()
                        .toLowerCase(Locale.ROOT);

                RequiredField existing = selectedFields.get(key);

                if (existing == null
                        || travelScopePriority(field.getPolicyType())
                        < travelScopePriority(existing.getPolicyType())) {

                    selectedFields.put(key, field);
                }
            }

            applicableFields = new ArrayList<>(selectedFields.values());

            applicableFields.sort((a, b) -> {

                int orderA = a.getSortOrder() == null
                        ? 0 : a.getSortOrder();

                int orderB = b.getSortOrder() == null
                        ? 0 : b.getSortOrder();

                int result = Integer.compare(orderA, orderB);

                if (result != 0) {
                    return result;
                }

                return Long.compare(
                        a.getId() == null ? 0L : a.getId(),
                        b.getId() == null ? 0L : b.getId());
            });
        }

        List<FormField> fields = applicableFields.stream()
                .map(f -> new FormField(
                        f.getFieldName(),
                        f.getDisplayLabel(),
                        f.getDataType().name(),
                        f.getSection() == null || f.getSection().isBlank()
                                ? "INSURANCE_DETAILS"
                                : f.getSection(),
                        !Boolean.FALSE.equals(f.getIsMandatory()),
                        f.getValidationRegex(),
                        f.getHelpText(),
                        f.getSortOrder() == null
                                ? 0 : f.getSortOrder()))
                .toList();

        return new FormDefinition(
                def.code(),
                def.label(),
                fields);
    }

    private int travelScopePriority(String policyType) {

        if (policyType == null || policyType.isBlank()) {
            return Integer.MAX_VALUE;
        }

        String[] policies = policyType.split(",");

        for (String policy : policies) {

            if ("TRAVEL".equalsIgnoreCase(policy.trim())) {
                return policies.length;
            }
        }

        return Integer.MAX_VALUE;
    }

    // ---------------- new customer phone verification ----------------

    @PostMapping("/phone-otp/send")
    public ResponseEntity<?> sendNewCustomerOtp(
            @RequestBody NewCustomerOtpSendRequest body) {

        if (body == null || isBlank(body.phone())) {
            return ResponseEntity.badRequest().body(Map.of(
                    "sent", false,
                    "message", "Please enter your phone number."));
        }

        try {

            OtpService.NewCustomerSendResult result =
                    otp.sendNewCustomerOtp(body.phone());

            return ResponseEntity.ok(Map.of(
                    "sent", true,
                    "challengeId", result.challengeId(),
                    "phoneMasked", result.phoneMasked(),
                    "expiresInSeconds", result.expiresInSeconds()));

        } catch (OtpService.OtpException e) {

            HttpStatus status = switch (e.getReason()) {
                case NO_PHONE, INVALID_CHALLENGE -> HttpStatus.BAD_REQUEST;
                case TOO_MANY_REQUESTS -> HttpStatus.TOO_MANY_REQUESTS;
                case SEND_FAILED -> HttpStatus.BAD_GATEWAY;
            };

            return ResponseEntity.status(status).body(Map.of(
                    "sent", false,
                    "message", e.getMessage()));
        }
    }

    /**
     * Verifies the phone OTP.
     *
     * This endpoint deliberately does not return customer details,
     * customer names, or client codes.
     */
    @PostMapping("/phone-otp/verify")
    public ResponseEntity<?> verifyNewCustomerOtp(
            @RequestBody NewCustomerOtpVerifyRequest body) {

        if (body == null
                || isBlank(body.challengeId())
                || isBlank(body.code())) {

            return ResponseEntity.badRequest().body(Map.of(
                    "verified", false,
                    "message", "Challenge ID and OTP are required."));
        }

        try {

            OtpService.NewCustomerVerifyResult result =
                    otp.verifyNewCustomerOtp(
                            body.challengeId(),
                            body.code());

            if (!result.verified()) {

                return ResponseEntity.badRequest().body(Map.of(
                        "verified", false,
                        "attemptsLeft", result.attemptsLeft(),
                        "message", result.message()));
            }

            String verifiedPhone =
                    otp.verifiedPhoneForToken(result.verificationToken());

            if (isBlank(verifiedPhone)) {

                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                        "verified", false,
                        "message",
                        "Phone verification expired. Please verify your number again."));
            }

            String normalizedPhone = normalizePhone(verifiedPhone);

            if (normalizedPhone.isBlank()) {

                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                        "verified", false,
                        "message",
                        "Phone verification expired. Please verify your number again."));
            }

            List<Client> matches = findClientsByPhone(normalizedPhone);

            Map<String, Object> response = new LinkedHashMap<>();

            response.put("verified", true);
            response.put("verificationToken", result.verificationToken());

            if (matches.isEmpty()) {

                response.put("existingClient", false);
                response.put("requiresIdentityCheck", false);
                response.put("newCustomerAllowed", true);
                response.put("client", null);

                response.put(
                        "message",
                        "Phone verified. You can continue as a new customer.");

                return ResponseEntity.ok(response);
            }

            response.put("existingClient", true);
            response.put("requiresIdentityCheck", true);
            response.put("newCustomerAllowed", false);
            response.put("client", null);

            response.put(
                    "message",
                    "Phone verified. Please verify your identity to continue.");

            return ResponseEntity.ok(response);

        } catch (OtpService.OtpException e) {

            return ResponseEntity.badRequest().body(Map.of(
                    "verified", false,
                    "message", e.getMessage()));
        }
    }

    // ---------------- existing customer identity verification ----------------

    /**
     * Identifies an existing customer using:
     * 1. A valid phone OTP verification token.
     * 2. The date of birth stored against that customer.
     * 3. The last four characters of the stored identity number.
     *
     * The customer profile is returned only when exactly one record matches.
     */
    @Transactional(readOnly = true)
    @PostMapping("/phone-otp/identity-verify")
    public ResponseEntity<?> verifyExistingCustomerIdentity(
            @RequestBody ExistingCustomerIdentityVerifyRequest body) {

        if (body == null
                || isBlank(body.verificationToken())
                || body.dateOfBirth() == null
                || isBlank(body.identityLast4())) {

            return ResponseEntity.badRequest().body(Map.of(
                    "verified", false,
                    "message", IDENTITY_FAILURE_MESSAGE));
        }

        // Reject future dates of birth on the server.
        if (body.dateOfBirth().isAfter(LocalDate.now())) {

            return ResponseEntity.badRequest().body(Map.of(
                    "verified", false,
                    "message", IDENTITY_FAILURE_MESSAGE));
        }

        String suppliedLast4 =
                normalizeIdentityLast4(body.identityLast4());

        if (suppliedLast4.length() != 4) {

            return ResponseEntity.badRequest().body(Map.of(
                    "verified", false,
                    "message", IDENTITY_FAILURE_MESSAGE));
        }

        String verifiedPhone =
                otp.verifiedPhoneForToken(body.verificationToken());

        if (isBlank(verifiedPhone)) {

            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "verified", false,
                    "message",
                    "Phone verification expired. Please verify your number again."));
        }

        String normalizedPhone = normalizePhone(verifiedPhone);

        if (normalizedPhone.isBlank()) {

            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "verified", false,
                    "message",
                    "Phone verification expired. Please verify your number again."));
        }

        List<Client> phoneMatches = findClientsByPhone(normalizedPhone);

        List<Client> identityMatches = phoneMatches.stream()
                .filter(client -> client != null)
                .filter(client ->
                        body.dateOfBirth().equals(client.getDateOfBirth()))
                .filter(client ->
                        identityLast4Matches(
                                suppliedLast4,
                                client.getIdentityNumberLast4()))
                .toList();

        // Fail closed and count unsuccessful identity verification attempts.
        if (identityMatches.size() != 1) {

            int attemptsLeft =
                    otp.recordIdentityVerificationFailure(
                            body.verificationToken());

            if (attemptsLeft == 0) {

                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                        "verified", false,
                        "message",
                        "Too many unsuccessful identity checks. Please verify your phone number again."));
            }

            if (attemptsLeft < 0) {

                return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                        "verified", false,
                        "message",
                        "Phone verification expired. Please verify your number again."));
            }

            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "verified", false,
                    "message", IDENTITY_FAILURE_MESSAGE,
                    "attemptsLeft", attemptsLeft));
        }

        Client matchedClient = identityMatches.get(0);

        if (matchedClient.getId() == null) {

            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                    "verified", false,
                    "message", IDENTITY_FAILURE_MESSAGE));
        }

        // Bind this OTP token to the exact customer record.
        boolean authorized = otp.authorizeIdentityVerifiedClient(
                body.verificationToken(),
                matchedClient.getId());

        if (!authorized) {

            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of(
                    "verified", false,
                    "message",
                    "Phone verification expired. Please verify your number again."));
        }

        Map<String, Object> response = new LinkedHashMap<>();

        response.put("verified", true);
        response.put("client", buildClientDetails(matchedClient));
        response.put(
                "message",
                "Your identity has been verified successfully.");

        return ResponseEntity.ok(response);
    }

    // ---------------- customer matching helpers ----------------

    private List<Client> findClientsByPhone(String normalizedPhone) {

        if (isBlank(normalizedPhone)) {
            return List.of();
        }

        String phone = normalizePhone(normalizedPhone);

        if (phone.isBlank()) {
            return List.of();
        }

        // Do not log the number of matching customer records.
        return clientRepository.findAllByNormalizedPhone(phone);
    }

    /**
     * Compares normalized identity suffixes without decrypting the
     * complete stored identity number.
     */
    private static boolean identityLast4Matches(
            String suppliedLast4,
            String storedLast4) {

        if (isBlank(suppliedLast4) || isBlank(storedLast4)) {
            return false;
        }

        String normalizedStored =
                normalizeIdentityLast4(storedLast4);

        if (normalizedStored.length() != 4) {
            return false;
        }

        return MessageDigest.isEqual(
                suppliedLast4.getBytes(StandardCharsets.UTF_8),
                normalizedStored.getBytes(StandardCharsets.UTF_8));
    }

    private static String normalizeIdentityLast4(String value) {

        if (value == null) {
            return "";
        }

        return value.replaceAll("[^A-Za-z0-9]", "")
                .toUpperCase(Locale.ROOT);
    }

    /**
     * Confirms that a customer record belongs to the OTP-verified phone.
     */
    private boolean belongsToPhoneMatches(
            Client client,
            List<Client> phoneMatches) {

        if (client == null || client.getId() == null) {
            return false;
        }

        return phoneMatches.stream()
                .anyMatch(candidate ->
                        candidate != null
                                && candidate.getId() != null
                                && candidate.getId().equals(client.getId()));
    }

    /**
     * Returns customer details only after the required authorization.
     * The complete identity number is never returned.
     */
    private Map<String, Object> buildClientDetails(Client client) {

        Map<String, Object> clientDetails = new LinkedHashMap<>();

        clientDetails.put("clientCode", client.getClientCode());
        clientDetails.put("name", client.getName());
        clientDetails.put("email", client.getEmail());

        clientDetails.put(
                "phoneMasked",
                client.getPhone() == null
                        ? null
                        : OtpService.maskPhone(client.getPhone()));

        clientDetails.put("dateOfBirth", client.getDateOfBirth());
        clientDetails.put("gender", client.getGender());
        clientDetails.put("nationality", client.getNationality());
        clientDetails.put("countryOfResidence", client.getCountryOfResidence());

        clientDetails.put("identityCountry", client.getIdentityCountry());
        clientDetails.put("identityType", client.getIdentityType());

        clientDetails.put(
                "identityNumberMasked",
                IdentityProtectionService.mask(
                        client.getIdentityNumberLast4()));

        return clientDetails;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Normalizes Indian phone numbers by removing formatting characters
     * and removing the leading 91 country code when present.
     */
    private static String normalizePhone(String phone) {

        if (phone == null || phone.isBlank()) {
            return "";
        }

        String digits = phone.replaceAll("\\D", "");

        if (digits.startsWith("91") && digits.length() == 12) {
            return digits.substring(2);
        }

        return digits;
    }

    // ---------------- personal form links ----------------

    @GetMapping("/form-links/{token}")
    public Map<String, Object> link(@PathVariable String token) {

        FormLinkService.FormLink link = requireLink(token);
        Client client = submissions.clientOf(link).orElse(null);

        Map<String, Object> body = new LinkedHashMap<>();

        body.put("valid", true);
        body.put("insuranceType", link.insuranceType());

        body.put(
                "insuranceTypeLabel",
                link.insuranceType() == null
                        ? null
                        : masterData.insuranceType(link.insuranceType())
                                .map(InsuranceTypeDef::label)
                                .orElse(null));

        body.put("requestId", link.requestId());
        body.put("existingClient", client != null);

        if (client == null) {
            body.put("client", null);
        } else {
            body.put("client", buildClientDetails(client));
        }

        List<String> missing = new ArrayList<>();
        Map<String, String> prefill = new LinkedHashMap<>();

        if (link.requestId() != null) {

            for (MissingField m : missingFieldRepository
                    .findByQuotationRequestIdAndStatus(
                            link.requestId(),
                            "OPEN")) {

                missing.add(m.getRequiredField().getFieldName());
            }

            for (RequestFieldValue v : fieldValueRepository
                    .findByQuotationRequestId(link.requestId())) {

                RequiredField rf = v.getRequiredField();

                if (rf != null
                        && !"identityNumber".equals(rf.getFieldName())
                        && !GenericSubmissionService.APPLICANT_FIELDS
                                .contains(rf.getFieldName())) {

                    prefill.put(
                            rf.getFieldName(),
                            v.getFieldValue());
                }
            }
        }

        body.put("missingFields", missing);
        body.put("prefill", prefill);

        return body;
    }

    @PostMapping("/form-links/{token}/otp/send")
    public ResponseEntity<?> sendOtp(@PathVariable String token) {

        FormLinkService.FormLink link = requireLink(token);
        Client client = submissions.clientOf(link).orElse(null);

        if (client == null) {

            return ResponseEntity.badRequest().body(Map.of(
                    "message",
                    "There is no saved client record for this link, so no verification is needed."));
        }

        try {

            OtpService.SendResult r =
                    otp.send(token, client.getPhone());

            return ResponseEntity.ok(Map.of(
                    "sent", true,
                    "phoneMasked", r.phoneMasked(),
                    "expiresInSeconds", r.expiresInSeconds()));

        } catch (OtpService.OtpException e) {

            HttpStatus status = switch (e.getReason()) {
                case NO_PHONE -> HttpStatus.BAD_REQUEST;
                case TOO_MANY_REQUESTS -> HttpStatus.TOO_MANY_REQUESTS;
                case SEND_FAILED -> HttpStatus.BAD_GATEWAY;
                default -> HttpStatus.BAD_REQUEST;
            };

            return ResponseEntity.status(status).body(Map.of(
                    "message", e.getMessage()));
        }
    }

    public record OtpVerifyRequest(String code) {
    }

    @PostMapping("/form-links/{token}/otp/verify")
    public ResponseEntity<?> verifyOtp(
            @PathVariable String token,
            @RequestBody OtpVerifyRequest body) {

        requireLink(token);

        OtpService.VerifyResult r =
                otp.verify(
                        token,
                        body == null ? null : body.code());

        if (r.verified()) {
            return ResponseEntity.ok(Map.of("verified", true));
        }

        return ResponseEntity.badRequest().body(Map.of(
                "verified", false,
                "attemptsLeft", r.attemptsLeft(),
                "message", r.message()));
    }

    // ---------------- submit ----------------

    @PostMapping("/form-links/{token}/submit")
    public GenericSubmissionService.Result submitWithLink(
            @PathVariable String token,
            @RequestBody GenericSubmissionService.Submission body) {

        requireLink(token);
        return submissions.submit(token, null, body);
    }

    @PostMapping("/forms/{type}/submit")
    public GenericSubmissionService.Result submit(
            @PathVariable String type,
            @RequestBody GenericSubmissionService.Submission body) {

        return submissions.submit(null, type, body);
    }

    private FormLinkService.FormLink requireLink(String token) {

        FormLinkService.FormLink link = formLinks.find(token)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "This link is not valid."));

        if (link.isExpired()) {
            throw new ResponseStatusException(
                    HttpStatus.GONE,
                    "This link has expired.");
        }

        return link;
    }
}
