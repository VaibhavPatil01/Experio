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

@Component
class VerificationEmailListener {

    private static final Logger log = LoggerFactory.getLogger(VerificationEmailListener.class);

    private final JavaMailSender mailSender;
    private final EmailProperties emailProperties;
    private final AuthProperties authProperties;

    VerificationEmailListener(JavaMailSender mailSender, EmailProperties emailProperties, AuthProperties authProperties) {
        this.mailSender = mailSender;
        this.emailProperties = emailProperties;
        this.authProperties = authProperties;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void onVerificationEmailRequested(VerificationEmailRequested event) {
        String verificationLink = UriComponentsBuilder.fromUriString(authProperties.emailVerificationUrl())
                .queryParam("token", event.rawToken())
                .build()
                .toUriString();

        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(emailProperties.from());
        message.setTo(event.email());
        message.setSubject("Verify your email for Experio");
        message.setText("""
				Hi %s,

				Please verify your email address by opening the link below:
				%s

				This link expires in %d hours. If you did not create an Experio account, you can ignore this email.
				""".formatted(event.displayName(), verificationLink, authProperties.emailVerificationTtl().toHours()));

        try {
            mailSender.send(message);
            log.info("Verification email sent for user {}", event.userId());
        } catch (MailException e) {
            log.error("Failed to send verification email for user {}", event.userId(), e);
        }
    }
}
