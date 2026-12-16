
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

        if (reminderAfterMinutes < 1) {
            throw new IllegalArgumentException(
                    "Quotation reminder delay must be at least 1 minute."
            );
        }

        if (responseDeadlineMinutes < 1) {
            throw new IllegalArgumentException(
                    "Quotation response deadline must be at least 1 minute."
            );
        }

        if (reminderAfterMinutes >= responseDeadlineMinutes) {
            throw new IllegalArgumentException(
                    "Reminder delay must be shorter than response deadline."
            );
        }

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
                                "PENDING"
                        );

        log.info(
                "Found {} quotations eligible for response processing",
                pendingQuotations.size()
        );

        int remindersSent = 0;
        int quotationsClosed = 0;

        for (Quotation candidate : pendingQuotations) {

            try {

                Integer result = transactionTemplate.execute(
                        transactionStatus ->
                                processLockedQuotation(candidate.getId())
                );

                if (result == null) {
                    continue;
                }

                if (result == REMINDER_SENT) {
                    remindersSent++;
                } else if (result == QUOTATION_CLOSED) {
                    quotationsClosed++;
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

        // Calculate automatic closure from the original quotation sent time.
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

        // STEP 1: Close unanswered quotations after the response deadline.
        if (!now.isBefore(closureDueAt)) {

            quotation.setClosedAt(now);
            quotation.setClosureReason("NO_RESPONSE");

            // Revoke the customer response token.
            quotation.setResponseToken(null);
            quotation.setResponseTokenExpiresAt(null);

            // Keep responseStatus as PENDING.
            quotationRepository.save(quotation);

            quotationClosedEmail(quotation);

            log.info(
                    "Quotation {} closed due to no response. "
                            + "Response token revoked. "
                            + "Sent at: {}, deadline: {}, closed at: {}",
                    quotation.getQuotationNumber(),
                    sentAt,
                    closureDueAt,
                    now
            );

            return QUOTATION_CLOSED;
        }

        // STEP 2: Send one reminder after the configured reminder delay.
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

    /**
     * Sends the reminder as a reply in the original quotation Gmail thread.
     */
    private boolean sendReminderEmail(Quotation quotation) {

        String email = getClientEmail(quotation);

        if (email == null || email.isBlank()) {

            log.warn(
                    "Cannot send reminder for quotation {}: "
                            + "client email is missing",
                    quotation.getQuotationNumber()
            );

            return false;
        }

        String threadId = quotation.getGmailThreadId();
        String originalMessageId = quotation.getGmailMessageId();

        if (threadId == null || threadId.isBlank()
                || originalMessageId == null
                || originalMessageId.isBlank()) {

            log.error(
                    "Cannot send reminder: Gmail thread details are missing "
                            + "for quotation {}",
                    quotation.getQuotationNumber()
            );

            return false;
        }

        // Use exactly the same subject as the original quotation email.
        String subject =
                "Your Insurance Quotation - "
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

            outboundMailer.sendReplyInThread(
                    email,
                    subject,
                    body,
                    threadId,
                    originalMessageId
            );

            log.info(
                    "Reminder sent in original Gmail thread. "
                            + "Quotation={}, threadId={}",
                    quotation.getQuotationNumber(),
                    threadId
            );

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

    /**
     * Sends the closure notification as a reply in the original
     * quotation Gmail thread.
     */
    private void quotationClosedEmail(Quotation quotation) {

        String email = getClientEmail(quotation);

        if (email == null || email.isBlank()) {

            log.warn(
                    "Cannot send closure email for quotation {}: "
                            + "client email is missing",
                    quotation.getQuotationNumber()
            );

            return;
        }

        String threadId = quotation.getGmailThreadId();
        String originalMessageId = quotation.getGmailMessageId();

        if (threadId == null || threadId.isBlank()
                || originalMessageId == null
                || originalMessageId.isBlank()) {

            log.error(
                    "Cannot send closure notification: Gmail thread "
                            + "details are missing for quotation {}",
                    quotation.getQuotationNumber()
            );

            return;
        }

        // Use exactly the same subject as the original quotation email.
        String subject =
                "Your Insurance Quotation - "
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

            outboundMailer.sendReplyInThread(
                    email,
                    subject,
                    body,
                    threadId,
                    originalMessageId
            );

            log.info(
                    "Closure notification sent in original Gmail thread. "
                            + "Quotation={}, threadId={}",
                    quotation.getQuotationNumber(),
                    threadId
            );

        } catch (RuntimeException e) {

            log.error(
                    "Failed to send closure notification for quotation {}",
                    quotation.getQuotationNumber(),
                    e
            );
        }
    }

    private String getClientEmail(Quotation quotation) {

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
