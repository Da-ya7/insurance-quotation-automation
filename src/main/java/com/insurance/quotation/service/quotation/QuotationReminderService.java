
package com.insurance.quotation.service.quotation;

import java.time.LocalDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.insurance.quotation.entity.Client;
import com.insurance.quotation.entity.Quotation;
import com.insurance.quotation.mailbox.OutboundMailer;
import com.insurance.quotation.repository.QuotationRepository;

@Service
@ConditionalOnProperty(
        name = "quotation.response.scheduler-enabled",
        havingValue = "true",
        matchIfMissing = false
)
public class QuotationReminderService {

    private static final Logger log =
            LoggerFactory.getLogger(QuotationReminderService.class);

    private static final int NO_ACTION = 0;
    private static final int REMINDER_SENT = 1;
    private static final int QUOTATION_CLOSED = 2;

    private final QuotationRepository quotationRepository;
    private final OutboundMailer outboundMailer;
    private final TransactionTemplate transactionTemplate;

    private final int reminderAfterMinutes;
    private final int responseDeadlineMinutes;

    public QuotationReminderService(
            QuotationRepository quotationRepository,
            OutboundMailer outboundMailer,
            PlatformTransactionManager transactionManager,
            @Value("${quotation.response.reminder-after-minutes:5}")
            int reminderAfterMinutes,
            @Value("${quotation.response.response-deadline-minutes:10}")
            int responseDeadlineMinutes) {

        this.quotationRepository = quotationRepository;
        this.outboundMailer = outboundMailer;
        this.transactionTemplate =
                new TransactionTemplate(transactionManager);

        this.reminderAfterMinutes = reminderAfterMinutes;
        this.responseDeadlineMinutes = responseDeadlineMinutes;

        log.info(
                "QUOTATION RESPONSE CONFIGURATION: "
                        + "reminderAfterMinutes={}, "
                        + "responseDeadlineMinutes={}",
                this.reminderAfterMinutes,
                this.responseDeadlineMinutes
        );
    }

    @Scheduled(
            fixedDelayString =
                    "${quotation.response.scheduler-delay-ms:10000}"
    )
    public void processPendingQuotations() {

        log.info("Starting quotation response processing");

        List<Quotation> pendingQuotations =
                quotationRepository
                        .findByResponseStatusAndClosedAtIsNullAndSentAtIsNotNull(
                                "PENDING");

        log.info(
                "Found {} quotations eligible for response processing",
                pendingQuotations.size()
        );

        int remindersSent = 0;
        int quotationsClosed = 0;

        for (Quotation candidate : pendingQuotations) {

            try {

                if (!"SENT".equalsIgnoreCase(quotation.getStatus())) {
                    continue;
                }

                if (!"PENDING".equalsIgnoreCase(
                        quotation.getResponseStatus())) {
                    continue;
                }

                if (quotation.getClosedAt() != null
                        || quotation.getSentAt() == null
                        || quotation.getPdfPath() == null
                        || quotation.getPdfPath().isBlank()) {
                    continue;
                }

                Integer reminderCount =
                        quotation.getReminderCount() != null
                                ? quotation.getReminderCount()
                                : 0;

                // STEP 1:
                // Send reminder exactly 5 minutes after original quotation email.
                if (reminderCount == 0) {

                    LocalDateTime reminderDueAt =
                            quotation.getSentAt()
                                    .plusMinutes(reminderAfterMinutes);

                    LocalDateTime now = LocalDateTime.now();

                    log.info(
                            "Quotation {}: original email sent at {}, "
                                    + "reminder due at {}, current time {}",
                            quotation.getQuotationNumber(),
                            quotation.getSentAt(),
                            reminderDueAt,
                            now
                    );

                    if (!now.isBefore(reminderDueAt)) {

                        boolean sent =
                                sendReminderEmail(quotation);

                        if (sent) {

                            quotation.setReminderSentAt(
                                    LocalDateTime.now());

                            quotation.setReminderCount(1);

                            quotationRepository.save(quotation);

                            remindersSent++;

                            log.info(
                                    "Reminder successfully sent for quotation {} "
                                            + "at {}",
                                    quotation.getQuotationNumber(),
                                    quotation.getReminderSentAt()
                            );
                        }
                    }

                    // Never close in the same processing step as reminder.
                    continue;
                }

                if (quotation.getReminderSentAt() != null) {

                    LocalDateTime closureDueAt =
                            quotation.getReminderSentAt()
                                    .plusMinutes(closeAfterReminderMinutes);

                    LocalDateTime now = LocalDateTime.now();

                    log.info(
                            "Quotation {}: reminder sent at {}, "
                                    + "closure due at {}, current time {}",
                            quotation.getQuotationNumber(),
                            quotation.getReminderSentAt(),
                            closureDueAt,
                            now
                    );

                    if (!now.isBefore(closureDueAt)
                            && "PENDING".equalsIgnoreCase(
                                    quotation.getResponseStatus())
                            && quotation.getClosedAt() == null) {

                        quotation.setClosedAt(now);
                        quotation.setClosureReason("NO_RESPONSE");

                        quotationRepository.save(quotation);

                        quotationClosedEmail(quotation);

                        quotationsClosed++;

                        log.info(
                                "Quotation {} closed due to no response at {}",
                                quotation.getQuotationNumber(),
                                now
                        );
                    }
                }

            } catch (RuntimeException e) {

                log.error(
                        "Failed to process response for quotation ID {}",
                        candidate.getId(),
                        e
                );
            }
        }

        log.info(
                "Quotation response processing completed. "
                        + "Reminders sent: {}, quotations closed: {}",
                remindersSent,
                quotationsClosed
        );
    }

    private int processLockedQuotation(Long quotationId) {

        Quotation quotation =
                quotationRepository.findPendingQuotationForUpdate(
                        quotationId
                ).orElse(null);

        if (quotation == null) {
            return NO_ACTION;
        }

        if (!"SENT".equalsIgnoreCase(quotation.getStatus())
                || !"PENDING".equalsIgnoreCase(
                        quotation.getResponseStatus())
                || quotation.getClosedAt() != null
                || quotation.getSentAt() == null
                || quotation.getPdfPath() == null
                || quotation.getPdfPath().isBlank()) {

            log.debug(
                    "Quotation {} skipped because it does not meet "
                            + "the pending response conditions",
                    quotationId
            );

            return NO_ACTION;
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime sentAt = quotation.getSentAt();

        // Calculate automatic closure from the original sent timestamp.
        LocalDateTime closureDueAt =
                sentAt.plusMinutes(responseDeadlineMinutes);

        log.info(
                "DEADLINE DEBUG: quotationId={}, quotationNumber={}, "
                        + "sentAt={}, now={}, responseDeadlineMinutes={}, "
                        + "closureDueAt={}, shouldClose={}",
                quotationId,
                quotation.getQuotationNumber(),
                sentAt,
                now,
                responseDeadlineMinutes,
                closureDueAt,
                !now.isBefore(closureDueAt)
        );

        // STEP 1: Close unanswered quotations after 10 minutes.
        if (!now.isBefore(closureDueAt)) {

            quotation.setClosedAt(now);
            quotation.setClosureReason("NO_RESPONSE");

            // Keep responseStatus as PENDING.
            quotationRepository.save(quotation);

            quotationClosedEmail(quotation);

            log.info(
                    "Quotation {} closed due to no response. "
                            + "Sent at: {}, deadline: {}, closed at: {}",
                    quotation.getQuotationNumber(),
                    sentAt,
                    closureDueAt,
                    now
            );

            return QUOTATION_CLOSED;
        }

        // STEP 2: Send one reminder after 5 minutes.
        Integer reminderCount =
                quotation.getReminderCount() != null
                        ? quotation.getReminderCount()
                        : 0;

        if (reminderCount == 0) {

            LocalDateTime reminderDueAt =
                    sentAt.plusMinutes(reminderAfterMinutes);

            log.info(
                    "REMINDER DEBUG: quotationId={}, sentAt={}, "
                            + "reminderAfterMinutes={}, reminderDueAt={}, "
                            + "shouldSendReminder={}",
                    quotationId,
                    sentAt,
                    reminderAfterMinutes,
                    reminderDueAt,
                    !now.isBefore(reminderDueAt)
            );

            if (!now.isBefore(reminderDueAt)) {

                boolean sent = sendReminderEmail(quotation);

                if (sent) {

                    quotation.setReminderSentAt(now);
                    quotation.setReminderCount(1);

                    quotationRepository.save(quotation);

                    log.info(
                            "Reminder sent for quotation {} at {}",
                            quotation.getQuotationNumber(),
                            now
                    );

                    return REMINDER_SENT;
                }
            }
        }

        return NO_ACTION;
    }

    private boolean sendReminderEmail(
            Quotation quotation) {

        String email = getClientEmail(quotation);

        if (email == null || email.isBlank()) {

            log.warn(
                    "Cannot send reminder for quotation {}: "
                            + "client email is missing",
                    quotation.getQuotationNumber()
            );

            return false;
        }

        String subject =
                "Reminder: Quotation Awaiting Your Response - "
                        + quotation.getQuotationNumber();

        String body =
                "Dear Customer,\n\n"
                        + "We would like to remind you that the quotation "
                        + "below is awaiting your response.\n\n"
                        + "Quotation Number: "
                        + quotation.getQuotationNumber()
                        + "\n"
                        + "Amount: "
                        + quotation.getCurrency()
                        + " "
                        + quotation.getTotalAmount()
                        + "\n\n"
                        + "Please refer to the original quotation email "
                        + "and use the Accept or Reject option to submit "
                        + "your decision.\n\n"
                        + "If you have already responded, please disregard "
                        + "this reminder.\n\n"
                        + "Regards,\n"
                        + "Insurance Quotation Team";

        try {

            outboundMailer.sendPlain(email, subject, body);

            return true;

        } catch (RuntimeException e) {

            log.error(
                    "Failed to send reminder for quotation {}",
                    quotation.getQuotationNumber(),
                    e
            );

            return false;
        }
    }

    private void quotationClosedEmail(
            Quotation quotation) {

        String email = getClientEmail(quotation);

        if (email == null || email.isBlank()) {

            log.warn(
                    "Cannot send closure email for quotation {}: "
                            + "client email is missing",
                    quotation.getQuotationNumber()
            );

            return;
        }

        String subject =
                "Quotation Closure Notification - "
                        + quotation.getQuotationNumber();

        String body =
                "Dear Customer,\n\n"
                        + "We have not received your response within "
                        + responseDeadlineMinutes
                        + " minutes from the date the quotation was sent.\n\n"
                        + "Quotation Number: "
                        + quotation.getQuotationNumber()
                        + "\n\n"
                        + "The quotation has now been closed due to "
                        + "no response.\n\n"
                        + "If you are still interested, please contact "
                        + "our team to request a new quotation.\n\n"
                        + "Regards,\n"
                        + "Insurance Quotation Team";

        try {

            outboundMailer.sendPlain(email, subject, body);

        } catch (RuntimeException e) {

            log.error(
                    "Failed to send closure notification for quotation {}",
                    quotation.getQuotationNumber(),
                    e
            );
        }
    }

    private String getClientEmail(
            Quotation quotation) {

        if (quotation == null
                || quotation.getQuotationRequest() == null) {

            return null;
        }

        Client client =
                quotation.getQuotationRequest().getClient();

        if (client == null) {
            return null;
        }

        return client.getEmail();
    }
}
