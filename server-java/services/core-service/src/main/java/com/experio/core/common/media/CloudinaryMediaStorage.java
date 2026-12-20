package com.experio.core.common.media;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Cloudinary's upload API, called directly (no SDK: two endpoints and one signature rule).
 * <p>
 * <b>Signed uploads.</b> Every call carries {@code signature = SHA-1(sorted params + api_secret)}, so
 * only this service, which holds the secret, can write to the account. The secret itself is never sent.
 * <p>
 * Files are stored under fixed ids ({@code avatars/<userId>}) with {@code overwrite}: a new upload
 * replaces the old file instead of leaving it behind. {@code invalidate} purges the CDN copy, and the
 * returned URL carries a new version number, so nobody keeps seeing the previous picture.
 */
@Component
class CloudinaryMediaStorage implements MediaStorage {

    private static final ParameterizedTypeReference<Map<String, Object>> JSON = new ParameterizedTypeReference<>() {
    };

    private final MediaProperties properties;
    private final RestClient http;
    private final Clock clock;

    CloudinaryMediaStorage(MediaProperties properties, RestClient.Builder builder, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(30)); // a 5 MB upload on a slow link
        this.http = builder.requestFactory(requestFactory).build();
    }

    @Override
    public String store(String id, Kind kind, byte[] content, String fileName) {
        Map<String, String> params = signed(Map.of(
                "public_id", properties.folder() + "/" + id,
                "overwrite", "true",
                "invalidate", "true"));
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        params.forEach(form::add);
        form.add("file", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return fileName;
            }
        });

        Map<String, Object> response = call("upload", kind, form);
        if (response == null || !(response.get("secure_url") instanceof String url)) {
            throw new MediaStorageUnavailableException("Cloudinary upload answered without secure_url");
        }
        return url;
    }

    @Override
    public void delete(String id, Kind kind) {
        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        signed(Map.of("public_id", properties.folder() + "/" + id, "invalidate", "true")).forEach(form::add);
        call("destroy", kind, form); // "not found" is a normal answer, not an error
    }

    private Map<String, Object> call(String action, Kind kind, MultiValueMap<String, Object> form) {
        if (!properties.configured()) {
            throw new MediaStorageUnavailableException("Cloudinary is not configured");
        }
        String resourceType = kind == Kind.IMAGE ? "image" : "raw"; // raw = served as-is (PDF, DOCX)
        try {
            return http.post()
                    .uri(properties.apiBaseUrl() + "/{cloud}/{type}/{action}", properties.cloudName(), resourceType, action)
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(form)
                    .retrieve()
                    .body(JSON);
        } catch (RestClientException e) {
            throw new MediaStorageUnavailableException("Cloudinary " + action + " failed: " + e.getMessage(), e);
        }
    }

    /** Adds timestamp, api_key and the signature over the sorted parameters. */
    private Map<String, String> signed(Map<String, String> params) {
        TreeMap<String, String> toSign = new TreeMap<>(params);
        toSign.put("timestamp", String.valueOf(clock.instant().getEpochSecond()));
        String payload = toSign.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining("&"));
        Map<String, String> result = new TreeMap<>(toSign);
        result.put("api_key", properties.apiKey());
        result.put("signature", sha1Hex(payload + properties.apiSecret()));
        return result;
    }

    static String sha1Hex(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is required by every Java runtime", e);
        }
    }
}
