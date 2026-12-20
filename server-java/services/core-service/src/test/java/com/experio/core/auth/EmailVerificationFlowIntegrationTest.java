package com.experio.core.auth;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class EmailVerificationFlowIntegrationTest {

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private EmailVerificationService emailVerificationService;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void verify_marksEmailAsVerified_andLinkWorksOnlyOnce() {
        registrationService.register("verify-ok@example.com", "Verify", "S3cret!pass");
        String token = lastEmailedToken();

        emailVerificationService.verify(token);

        assertThat(userRepository.findByEmail("verify-ok@example.com").orElseThrow().isEmailVerified()).isTrue();
        assertThatThrownBy(() -> emailVerificationService.verify(token))
                .isInstanceOf(InvalidTokenException.class);
    }

    @Test
    void resend_sendsNewLink_andOldLinkStopsWorking() {
        registrationService.register("resend@example.com", "Resend", "S3cret!pass");
        String oldToken = lastEmailedToken();

        emailVerificationService.resend("Resend@Example.com");
        String newToken = lastEmailedToken();

        assertThat(newToken).isNotEqualTo(oldToken);
        assertThatThrownBy(() -> emailVerificationService.verify(oldToken))
                .isInstanceOf(InvalidTokenException.class);
        emailVerificationService.verify(newToken);
    }

    @Test
    void resend_sendsNothing_forUnknownOrAlreadyVerifiedEmail() {
        registrationService.register("already-verified@example.com", "Done", "S3cret!pass");
        emailVerificationService.verify(lastEmailedToken());
        clearInvocations(mailSender);

        emailVerificationService.resend("already-verified@example.com");
        emailVerificationService.resend("nobody@example.com");

        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    private String lastEmailedToken() {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, atLeastOnce()).send(captor.capture());
        return captor.getValue().getText().replaceAll("(?s).*token=([A-Za-z0-9_-]+).*", "$1");
    }
}
