package com.experio.core.auth;

import com.experio.core.common.mail.EmailProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.UUID;

/**
 * Sends the account emails (verification, password reset) AFTER the transaction that created the
 * token commits: a rolled-back token never produces an email with a dead link.
 */
@Component
class AuthEmailListener {

    private static final Logger log = LoggerFactory.getLogger(AuthEmailListener.class);

    private final JavaMailSender mailSender;
    private final EmailProperties emailProperties;
    private final AuthProperties authProperties;

    AuthEmailListener(JavaMailSender mailSender, EmailProperties emailProperties, AuthProperties authProperties) {
        this.mailSender = mailSender;
        this.emailProperties = emailProperties;
        this.authProperties = authProperties;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onVerificationEmailRequested(VerificationEmailRequested event) {
        send(event.userId(), event.email(), "Verify your email for Experio", """
                Hi %s,

                Please verify your email address by opening the link below:
                %s

                This link expires in %d hours. If you did not create an Experio account, you can ignore this email.
                """.formatted(event.displayName(), link(authProperties.emailVerificationUrl(), event.rawToken()),
                authProperties.emailVerificationTtl().toHours()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onPasswordResetEmailRequested(PasswordResetEmailRequested event) {
        send(event.userId(), event.email(), "Reset your Experio password", """
                Hi %s,

                Someone (hopefully you) asked to reset the password of your Experio account.
                Choose a new password here:
                %s

                This link works once and expires in %d minutes. If you did not ask for it, ignore this
                email: your password stays as it is.
                """.formatted(event.displayName(), link(authProperties.passwordResetUrl(), event.rawToken()),
                authProperties.passwordResetTtl().toMinutes()));
    }

    private static String link(String page, String rawToken) {
        return UriComponentsBuilder.fromUriString(page).queryParam("token", rawToken).build().toUriString();
    }

    private void send(UUID userId, String to, String subject, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(emailProperties.from());
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        try {
            mailSender.send(message);
            log.info("Email '{}' sent for user {}", subject, userId);
        } catch (MailException e) {
            // The token stays valid: the user can ask again. Never log the link (it is a credential).
            log.error("Failed to send email '{}' for user {}", subject, userId, e);
        }
    }
}
