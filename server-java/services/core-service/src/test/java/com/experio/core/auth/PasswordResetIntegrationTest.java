package com.experio.core.auth;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.user.User;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PasswordResetIntegrationTest {

    private static final Pattern TOKEN = Pattern.compile("reset-password\\?token=([A-Za-z0-9_-]+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private SessionService sessionService;

    @Autowired
    private LoginService loginService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void theEmailedLink_setsANewPassword_once_andLogsOutEverySession() throws Exception {
        String email = "forgetful-" + UUID.randomUUID() + "@example.com";
        User user = registrationService.register(email, "Forgetful", "old-password");
        IssuedRefreshToken oldSession = refreshTokenService.startSession(user);

        String token = requestResetAndReadToken(email);
        reset(token, "brand-new-password").andExpect(status().isNoContent());

        // Old password and old sessions are dead; the new password works (opening the link verified the email)
        assertThatThrownBy(() -> sessionService.refresh(oldSession.rawValue())).isInstanceOf(InvalidRefreshTokenException.class);
        assertThatThrownBy(() -> loginService.login(email, "old-password")).isInstanceOf(InvalidCredentialsException.class);
        assertThat(loginService.login(email, "brand-new-password").accessToken().value()).isNotBlank();

        // The link works once
        reset(token, "another-password")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void onlyTheNewestLinkWorks() throws Exception {
        String email = "twice-" + UUID.randomUUID() + "@example.com";
        registrationService.register(email, "Twice", "old-password");

        String first = requestResetAndReadToken(email);
        String second = requestResetAndReadToken(email);

        reset(first, "brand-new-password").andExpect(status().isBadRequest());
        reset(second, "brand-new-password").andExpect(status().isNoContent());
    }

    @Test
    void anUnknownEmail_getsTheSameAnswer_andNoEmailIsSent() throws Exception {
        clearInvocations(mailSender);

        forgot("nobody-" + UUID.randomUUID() + "@example.com").andExpect(status().isAccepted());

        verify(mailSender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void invalidInput_isRejected() throws Exception {
        forgot("not-an-email").andExpect(status().isBadRequest());
        reset("whatever", "short").andExpect(status().isBadRequest());
        reset("never-issued-token", "long-enough-password")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    // ---------------------------------------------------------------- helpers

    private String requestResetAndReadToken(String email) throws Exception {
        clearInvocations(mailSender);
        forgot(email).andExpect(status().isAccepted());

        ArgumentCaptor<SimpleMailMessage> sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, atLeastOnce()).send(sent.capture());
        SimpleMailMessage mail = sent.getAllValues().getLast();
        assertThat(mail.getTo()).containsExactly(email);
        assertThat(mail.getSubject()).isEqualTo("Reset your Experio password");
        Matcher link = TOKEN.matcher(mail.getText());
        assertThat(link.find()).isTrue();
        // Only the hash is stored
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_tokens WHERE token_hash = ?", Long.class, link.group(1))).isZero();
        return link.group(1);
    }

    private ResultActions forgot(String email) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"" + email + "\"}"));
    }

    private ResultActions reset(String token, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"password\":\"" + password + "\"}"));
    }
}
