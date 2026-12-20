package com.experio.ai.resume;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Builds resume files in code, so tests need no binary fixtures in the repository and every test can
 * put its own unique words into the file.
 */
final class Resumes {

    private Resumes() {
    }

    /** A realistic resume body, long enough for the minimum text length. */
    static List<String> lines(String unique) {
        return List.of(
                "Asha Kulkarni - Backend Developer " + unique,
                "Experience",
                "- Built a payments service in Java and Spring Boot",
                "- Wrote REST APIs used by the mobile app and the admin portal",
                "- Moved the nightly reports from cron scripts to a job queue",
                "Projects",
                "- Interview experience platform with semantic search",
                "Skills",
                "Java, Spring Boot, PostgreSQL, Redis, Docker, Git",
                "Education",
                "B.E. Computer Engineering, 2025");
    }

    static byte[] pdf(List<String> lines) {
        return pdf(1, lines);
    }

    /** {@code pages} pages, each with all the lines. */
    static byte[] pdf(int pages, List<String> lines) {
        try (PDDocument document = new PDDocument()) {
            for (int p = 0; p < pages; p++) {
                PDPage page = new PDPage();
                document.addPage(page);
                write(document, page, lines);
            }
            return save(document);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A PDF that can only be opened with a password. */
    static byte[] passwordProtectedPdf(List<String> lines) {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            write(document, page, lines);
            StandardProtectionPolicy policy = new StandardProtectionPolicy("owner-secret", "user-secret", new AccessPermission());
            policy.setEncryptionKeyLength(128);
            document.protect(policy);
            return save(document);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** What a scanner produces: pages, but no text on them (only an image in reality). */
    static byte[] pdfWithoutText() {
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            return save(document);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A minimal but valid DOCX: one paragraph per line, with a tab and a line break to parse. */
    static byte[] docx(List<String> lines) {
        StringBuilder body = new StringBuilder();
        for (String line : lines) {
            body.append("<w:p><w:r><w:t xml:space=\"preserve\">").append(escape(line)).append("</w:t></w:r></w:p>");
        }
        body.append("<w:p><w:r><w:t>Tools</w:t><w:tab/><w:t>Kafka</w:t><w:br/><w:t>Maven</w:t></w:r></w:p>");
        String document = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>%s</w:body></w:document>
                """.formatted(body);
        return zip("word/document.xml", document);
    }

    /** A DOCX whose XML tries to read a local file through an external entity (XXE). */
    static byte[] docxWithExternalEntity(String path) {
        String document = """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE w:document [<!ENTITY secret SYSTEM "file:///%s">]>
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
                <w:p><w:r><w:t>&secret;</w:t></w:r></w:p></w:body></w:document>
                """.formatted(path.replace('\\', '/'));
        return zip("word/document.xml", document);
    }

    /** A ZIP holding something else (an .xlsx, a project archive...). */
    static byte[] zipWithoutDocument() {
        return zip("notes.txt", "Not a resume");
    }

    private static void write(PDDocument document, PDPage page, List<String> lines) throws IOException {
        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            content.beginText();
            content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 11);
            content.setLeading(16);
            content.newLineAtOffset(50, 740);
            for (String line : lines) {
                content.showText(line);
                content.newLine();
            }
            content.endText();
        }
    }

    private static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    private static byte[] zip(String entryName, String content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
            zip.write("<Types/>".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry(entryName));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
