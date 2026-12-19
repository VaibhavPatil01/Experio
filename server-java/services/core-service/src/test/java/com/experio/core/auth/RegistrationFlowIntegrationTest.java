package com.experio.core.auth;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.user.User;
import com.experio.core.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RegistrationFlowIntegrationTest {

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private UserTokenService userTokenService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void register_sendsVerificationEmailAfterCommit_withUsableToken() {
        User user = registrationService.register("flow-ok@example.com", "Flow", "S3cret!pass");

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        SimpleMailMessage mail = captor.getValue();

        assertThat(mail.getTo()).containsExactly("flow-ok@example.com");
        assertThat(mail.getText()).contains("http://localhost:5173/verify-email?token=");

        String token = mail.getText().replaceAll("(?s).*token=([A-Za-z0-9_-]+).*", "$1");
        User owner = userTokenService.consume(token, TokenPurpose.EMAIL_VERIFICATION);
        assertThat(owner.getId()).isEqualTo(user.getId());

        assertThat(profileCount("flow-ok@example.com")).isEqualTo(1);
    }

    @Test
    void register_doesNotSendEmail_whenSurroundingTransactionRollsBack() {
        transactionTemplate.executeWithoutResult(status -> {
            registrationService.register("flow-rollback@example.com", "Rollback", "S3cret!pass");
            status.setRollbackOnly();
        });

        verify(mailSender, never()).send(any(SimpleMailMessage.class));
        assertThat(userRepository.existsByEmail("flow-rollback@example.com")).isFalse();
        assertThat(profileCount("flow-rollback@example.com")).isZero();
    }

    private int profileCount(String email) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM user_profiles p JOIN users u ON u.id = p.user_id WHERE u.email = ?
                """, Integer.class, email);
    }
}
