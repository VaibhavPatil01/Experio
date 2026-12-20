package com.experio.core.profile;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.auth.RegistrationService;
import com.experio.core.user.AccountDeletionService;
import com.experio.core.user.User;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Profile picture and resume uploads against a fake Cloudinary that checks every signature. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ProfileMediaIntegrationTest {

    private static final String SECRET = "test-api-secret";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13};
    private static final byte[] PDF = "%PDF-1.7\n1 0 obj".getBytes(StandardCharsets.US_ASCII);

    /** (action, resource type, form fields) of every call the fake received */
    private record Call(String action, String type, Map<String, String> fields) {
    }

    private static final List<Call> calls = new CopyOnWriteArrayList<>();
    private static final HttpServer cloudinary = startFakeCloudinary();

    @DynamicPropertySource
    static void media(DynamicPropertyRegistry registry) {
        registry.add("experio.media.cloudinary.cloud-name", () -> "demo");
        registry.add("experio.media.cloudinary.api-key", () -> "key-123");
        registry.add("experio.media.cloudinary.api-secret", () -> SECRET);
        registry.add("experio.media.cloudinary.api-base-url", () -> "http://127.0.0.1:" + cloudinary.getAddress().getPort());
    }

    @AfterAll
    static void stop() {
        cloudinary.stop(0);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RegistrationService registrationService;

    @Autowired
    private AccountDeletionService accountDeletionService;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void aPicture_isStoredUnderTheUsersId_withASignedUpload_andShownWithTheirName() throws Exception {
        User user = user();

        upload("/api/v1/users/me/avatar", user, "me.png", PNG)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.avatarUrl").value("https://res.example.com/v1/experio/avatars/" + user.getId()));

        Call call = calls.getLast();
        assertThat(call.action()).isEqualTo("upload");
        assertThat(call.type()).isEqualTo("image");
        assertThat(call.fields()).containsEntry("public_id", "experio/avatars/" + user.getId())
                .containsEntry("overwrite", "true").containsEntry("api_key", "key-123")
                .doesNotContainValue(SECRET);
        mockMvc.perform(get("/api/v1/users/me").with(as(user)))
                .andExpect(jsonPath("$.avatarUrl").value("https://res.example.com/v1/experio/avatars/" + user.getId()));
        mockMvc.perform(get("/api/v1/users/" + user.getId() + "/profile"))
                .andExpect(jsonPath("$.avatarUrl").isNotEmpty());

        mockMvc.perform(delete("/api/v1/users/me/avatar").with(as(user))).andExpect(status().isNoContent());
        assertThat(calls.getLast().action()).isEqualTo("destroy");
        assertThat(jdbc.queryForObject("SELECT avatar_url FROM users WHERE id = ?", String.class, user.getId())).isNull();
    }

    @Test
    void theFileType_comesFromItsBytes_notItsName_andSizesAreLimited() throws Exception {
        User user = user();
        int before = calls.size();

        upload("/api/v1/users/me/avatar", user, "photo.png", "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_FILE_TYPE"));
        upload("/api/v1/users/me/resume", user, "cv.pdf", PNG)
                .andExpect(status().isUnsupportedMediaType());
        byte[] huge = new byte[(int) ProfileMediaService.MAX_AVATAR_BYTES + 1];
        System.arraycopy(PNG, 0, huge, 0, PNG.length);
        upload("/api/v1/users/me/avatar", user, "big.png", huge)
                .andExpect(status().is(413)) // 413 Content Too Large
                .andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));

        assertThat(calls).hasSize(before); // nothing reached the storage
    }

    @Test
    void aResume_isOwnerOnly_andGoesAwayWithTheAccount() throws Exception {
        User user = user();

        upload("/api/v1/users/me/resume", user, "C:\\Users\\me\\Asha Rao CV", PDF)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileName").value("Asha Rao CV.pdf"));
        assertThat(calls.getLast().type()).isEqualTo("raw");
        assertThat(calls.getLast().fields()).containsEntry("public_id", "experio/resumes/" + user.getId() + ".pdf");

        mockMvc.perform(get("/api/v1/users/me/profile").with(as(user)))
                .andExpect(jsonPath("$.resume.fileName").value("Asha Rao CV.pdf"));
        mockMvc.perform(get("/api/v1/users/" + user.getId() + "/profile"))
                .andExpect(jsonPath("$.resume").doesNotExist());

        int before = calls.size();
        accountDeletionService.deleteAccount(user.getId(), "password-123");
        List<String> deleted = calls.subList(before, calls.size()).stream()
                .filter(call -> call.action().equals("destroy")).map(call -> call.fields().get("public_id")).toList();
        assertThat(deleted).contains("experio/avatars/" + user.getId(), "experio/resumes/" + user.getId() + ".pdf");
    }

    // ---------------------------------------------------------------- helpers

    private User user() {
        User user = registrationService.register("media-" + UUID.randomUUID() + "@example.com", "Media", "password-123");
        jdbc.update("UPDATE users SET email_verified_at = now() WHERE id = ?", user.getId()); // public profiles are of verified users
        return user;
    }

    private ResultActions upload(String path, User user, String fileName, byte[] content) throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart(path).file(new MockMultipartFile("file", fileName, null, content));
        request.with(r -> {
            r.setMethod("PUT");
            return r;
        });
        return mockMvc.perform(request.with(as(user)));
    }

    private static RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getId().toString()).claim("roles", List.of("USER")));
    }

    /** Accepts only correctly signed calls, like Cloudinary: SHA-1 of the sorted parameters + secret. */
    private static HttpServer startFakeCloudinary() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/demo", exchange -> {
                String[] path = exchange.getRequestURI().getPath().split("/"); // /demo/{type}/{action}
                String boundary = exchange.getRequestHeaders().getFirst("Content-Type").replaceAll(".*boundary=\"?([^\";]+)\"?.*", "$1");
                Map<String, String> fields = textFields(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.ISO_8859_1), boundary);
                calls.add(new Call(path[3], path[2], fields));

                Map<String, String> signed = new TreeMap<>(fields);
                signed.keySet().removeAll(List.of("api_key", "signature", "file"));
                String payload = signed.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("&"));
                boolean valid = sha1(payload + SECRET).equals(fields.get("signature"));

                String body = valid ? "{\"secure_url\":\"https://res.example.com/v1/" + fields.get("public_id") + "\",\"result\":\"ok\"}"
                        : "{\"error\":{\"message\":\"Invalid Signature\"}}";
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(valid ? 200 : 401, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, String> textFields(String body, String boundary) {
        Map<String, String> fields = new TreeMap<>();
        Matcher part = Pattern.compile("name=\"([^\"]+)\"(; filename=\"[^\"]*\")?\\r\\n(?:[^\\r\\n]+\\r\\n)*\\r\\n(.*?)\\r\\n--" + Pattern.quote(boundary), Pattern.DOTALL)
                .matcher(body);
        while (part.find()) {
            fields.put(part.group(1), part.group(2) == null ? part.group(3) : "<file>");
        }
        return fields;
    }

    private static String sha1(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
