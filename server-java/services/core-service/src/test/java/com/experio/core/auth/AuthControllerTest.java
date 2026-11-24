package com.experio.core.auth;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import com.experio.core.config.SecurityConfig;
import com.experio.core.user.EmailAlreadyRegisteredException;
import com.experio.core.user.User;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private RegistrationService registrationService;

    @MockitoBean
    private EmailVerificationService emailVerificationService;

    @Test
    void register_returns201_withUserBody_andNoSecrets() throws Exception {
        User user = User.withPassword("vaibhav@example.com", "Vaibhav", "{bcrypt}hash");
        when(registrationService.register("vaibhav@example.com", "Vaibhav", "S3cret!pass")).thenReturn(user);

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"vaibhav@example.com","displayName":"Vaibhav","password":"S3cret!pass"}
								"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("vaibhav@example.com"))
                .andExpect(jsonPath("$.displayName").value("Vaibhav"))
                .andExpect(jsonPath("$.emailVerified").value(false))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    void register_returns400_withFieldErrors_whenInputIsInvalid() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"not-an-email","displayName":"","password":"short"}
								"""))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors.email").exists())
                .andExpect(jsonPath("$.errors.displayName").exists())
                .andExpect(jsonPath("$.errors.password").exists());

        verifyNoInteractions(registrationService);
    }

    @Test
    void register_returns409_whenEmailAlreadyRegistered() throws Exception {
        when(registrationService.register(any(), any(), any()))
                .thenThrow(new EmailAlreadyRegisteredException("taken@example.com"));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"taken@example.com","displayName":"X","password":"S3cret!pass"}
								"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Email already registered"));
    }

    @Test
    void register_returns400_forUnsupportedApiVersion() throws Exception {
        mockMvc.perform(post("/api/v2/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"a@example.com","displayName":"A","password":"S3cret!pass"}
								"""))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(registrationService);
    }

    @Test
    void verifyEmail_returns204_whenTokenIsValid() throws Exception {
        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"token":"valid-token"}
								"""))
                .andExpect(status().isNoContent());

        verify(emailVerificationService).verify("valid-token");
    }

    @Test
    void verifyEmail_returns400_whenTokenIsInvalid() throws Exception {
        doThrow(new InvalidTokenException()).when(emailVerificationService).verify("bad-token");

        mockMvc.perform(post("/api/v1/auth/verify-email")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"token":"bad-token"}
								"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid or expired token"));
    }

    @Test
    void resendVerification_returns202_evenForUnknownEmail() throws Exception {
        mockMvc.perform(post("/api/v1/auth/resend-verification")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
								{"email":"unknown@example.com"}
								"""))
                .andExpect(status().isAccepted());

        verify(emailVerificationService).resend("unknown@example.com");
    }

}
