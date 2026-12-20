package com.experio.ai.resume;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.web.ErrorResponseException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResumeTextExtractorTest {

    private final ResumeTextExtractor extractor = new ResumeTextExtractor(properties(200, 20_000));

    @Test
    void pdf_textIsExtractedInReadingOrder() {
        var resume = extractor.extract(Resumes.pdf(Resumes.lines("unique1")));

        assertThat(resume.text())
                .startsWith("Asha Kulkarni - Backend Developer unique1")
                .contains("Built a payments service in Java and Spring Boot")
                .endsWith("B.E. Computer Engineering, 2025");
        assertThat(resume.text().indexOf("Experience")).isLessThan(resume.text().indexOf("Education"));
        assertThat(resume.sha256()).hasSize(64);
        assertThat(resume.truncated()).isFalse();
    }

    @Test
    void docx_paragraphsTabsAndLineBreaksBecomePlainText() {
        var resume = extractor.extract(Resumes.docx(Resumes.lines("unique2")));

        assertThat(resume.text())
                .startsWith("Asha Kulkarni - Backend Developer unique2\nExperience\n")
                .endsWith("Tools\tKafka\nMaven");
    }

    @Test
    void theTypeComesFromTheBytes_notFromTheName() {
        assertThatThrownBy(() -> extractor.extract("plain text pretending to be a resume.pdf".getBytes(StandardCharsets.UTF_8)))
                .satisfies(e -> assertStatus(e, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "RESUME_TYPE_UNSUPPORTED"));
        // A ZIP, but no Word document inside
        assertThatThrownBy(() -> extractor.extract(Resumes.zipWithoutDocument()))
                .satisfies(e -> assertStatus(e, HttpStatus.UNSUPPORTED_MEDIA_TYPE, "RESUME_TYPE_UNSUPPORTED"));
    }

    @Test
    void filesWithoutUsableText_areRejectedWithAReason() {
        assertThatThrownBy(() -> extractor.extract(Resumes.pdfWithoutText()))
                .satisfies(e -> assertStatus(e, HttpStatus.UNPROCESSABLE_CONTENT, "RESUME_UNREADABLE"))
                .hasMessageContaining("Scanned");
        assertThatThrownBy(() -> extractor.extract(Resumes.passwordProtectedPdf(Resumes.lines("x"))))
                .satisfies(e -> assertStatus(e, HttpStatus.UNPROCESSABLE_CONTENT, "RESUME_UNREADABLE"))
                .hasMessageContaining("password");
        assertThatThrownBy(() -> extractor.extract(Resumes.pdf(11, Resumes.lines("x"))))
                .satisfies(e -> assertStatus(e, HttpStatus.UNPROCESSABLE_CONTENT, "RESUME_UNREADABLE"))
                .hasMessageContaining("10 pages");
        // Starts like a PDF, but is not one
        assertThatThrownBy(() -> extractor.extract("%PDF-1.7 and then nothing".getBytes(StandardCharsets.US_ASCII)))
                .satisfies(e -> assertStatus(e, HttpStatus.UNPROCESSABLE_CONTENT, "RESUME_UNREADABLE"));
    }

    @Test
    void docx_externalEntitiesAreNeverResolved(@TempDir Path dir) throws IOException {
        Path secret = Files.writeString(dir.resolve("secret.txt"), "TOP-SECRET-SERVER-FILE");

        assertThatThrownBy(() -> extractor.extract(Resumes.docxWithExternalEntity(secret.toAbsolutePath().toString())))
                .isInstanceOf(ErrorResponseException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("TOP-SECRET-SERVER-FILE"));
    }

    @Test
    void longResumes_areCutAtTheLimit() {
        ResumeTextExtractor small = new ResumeTextExtractor(properties(50, 100));

        var resume = small.extract(Resumes.pdf(Resumes.lines("unique3")));

        assertThat(resume.text()).hasSize(100);
        assertThat(resume.truncated()).isTrue();
    }

    @Test
    void normalize_removesNoiseButKeepsStructure() {
        assertThat(ResumeTextExtractor.normalize("  Name\r\n\r\n\r\n\r\nSkills   \n\tJava\u0000\u0007 \n"))
                .isEqualTo("Name\n\nSkills\n\tJava");
    }

    private static void assertStatus(Throwable e, HttpStatus status, String code) {
        assertThat(e).isInstanceOf(ResumeFileException.class);
        ResumeFileException error = (ResumeFileException) e;
        assertThat(error.getStatusCode()).isEqualTo(status);
        assertThat(error.getBody().getProperties()).containsEntry("code", code);
    }

    static ResumeProperties properties(int minChars, int maxChars) {
        return new ResumeProperties(minChars, maxChars, 10, 4, 0.6f, 15_000, 2, Duration.ofSeconds(1),
                Duration.ofMinutes(3), Duration.ofMinutes(2), 2, Duration.ofSeconds(15), Duration.ofHours(24));
    }
}
