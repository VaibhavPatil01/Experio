package com.experio.ai.resume;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Turns an uploaded resume into plain text. Runs inside the request, so a bad file is rejected at once
 * (415 / 422) instead of failing later in the background.
 * <p>
 * <b>The type comes from the bytes, not from the client.</b> File name and Content-Type are whatever
 * the client says; the first bytes are what the file is: {@code %PDF-} for a PDF, a ZIP header (and a
 * {@code word/document.xml} inside) for a DOCX.
 * <p>
 * <b>Untrusted input, parsed defensively:</b> a page limit for PDFs; for DOCX a cap on entries and on
 * uncompressed size (a "zip bomb" is a few KB that inflate to gigabytes) and an XML parser with DTDs
 * and external entities disabled (XXE: a document that makes the parser read local files or URLs).
 * <p>
 * DOCX without Apache POI: a DOCX is a ZIP with the text in {@code word/document.xml}. Reading that one
 * file with the JDK's zip and StAX classes is a few dozen lines; POI would add many megabytes of
 * dependencies for it.
 */
@Component
class ResumeTextExtractor {

    private static final int MAX_DOCX_ENTRIES = 2_000;
    private static final long MAX_DOCUMENT_XML_BYTES = 20L * 1024 * 1024;
    private static final String WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private final ResumeProperties properties;

    ResumeTextExtractor(ResumeProperties properties) {
        this.properties = properties;
    }

    record ExtractedResume(String text, String sha256, boolean truncated) {
    }

    ExtractedResume extract(byte[] bytes) {
        String raw;
        if (startsWith(bytes, "%PDF-".getBytes(StandardCharsets.US_ASCII))) {
            raw = pdfText(bytes);
        } else if (startsWith(bytes, new byte[]{'P', 'K', 3, 4})) {
            raw = docxText(bytes);
        } else {
            throw ResumeFileException.unsupportedType();
        }

        String text = normalize(raw);
        if (text.length() < properties.minTextChars()) {
            throw ResumeFileException.unreadable("No readable text found. Scanned (image-only) resumes are not "
                    + "supported: export your resume from the editor as PDF or DOCX.");
        }
        boolean truncated = text.length() > properties.maxTextChars();
        if (truncated) {
            int cut = properties.maxTextChars();
            if (Character.isHighSurrogate(text.charAt(cut - 1))) {
                cut--; // never split an emoji or other 2-char symbol in half
            }
            text = text.substring(0, cut);
        }
        return new ExtractedResume(text, sha256(bytes), truncated);
    }

    private String pdfText(byte[] bytes) {
        try (PDDocument document = Loader.loadPDF(bytes)) {
            if (document.getNumberOfPages() > properties.maxPdfPages()) {
                throw ResumeFileException.unreadable("A resume should not have more than "
                        + properties.maxPdfPages() + " pages.");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true); // reading order for two-column layouts
            return stripper.getText(document);
        } catch (InvalidPasswordException e) {
            throw ResumeFileException.unreadable("The PDF is password-protected. Upload a copy without a password.");
        } catch (IOException e) {
            throw ResumeFileException.unreadable("The PDF could not be read. It may be damaged.");
        }
    }

    private String docxText(byte[] bytes) {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            int entries = 0;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entries > MAX_DOCX_ENTRIES) {
                    break;
                }
                if (entry.getName().equals("word/document.xml")) {
                    return documentXmlText(readCapped(zip));
                }
            }
        } catch (IOException | XMLStreamException e) {
            throw ResumeFileException.unreadable("The DOCX file could not be read. It may be damaged.");
        }
        // A ZIP, but not a Word document (e.g. an .xlsx or a plain .zip)
        throw ResumeFileException.unsupportedType();
    }

    /** Reads one entry, but never more than the cap: the declared size in a ZIP header can lie. */
    private static byte[] readCapped(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > MAX_DOCUMENT_XML_BYTES) {
                throw new IOException("document.xml is larger than " + MAX_DOCUMENT_XML_BYTES + " bytes");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    /** Text runs ({@code w:t}) in order; a paragraph ({@code w:p}) ends a line. */
    private static String documentXmlText(byte[] xml) throws XMLStreamException {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);

        XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
        StringBuilder text = new StringBuilder();
        boolean inText = false;
        try {
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.START_ELEMENT && WORD_NS.equals(reader.getNamespaceURI())) {
                    switch (reader.getLocalName()) {
                        case "t" -> inText = true;
                        case "tab" -> text.append('\t');
                        case "br", "cr" -> text.append('\n');
                        default -> { }
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT && WORD_NS.equals(reader.getNamespaceURI())) {
                    switch (reader.getLocalName()) {
                        case "t" -> inText = false;
                        case "p" -> text.append('\n');
                        default -> { }
                    }
                } else if (inText && (event == XMLStreamConstants.CHARACTERS || event == XMLStreamConstants.CDATA)) {
                    text.append(reader.getText());
                }
            }
        } finally {
            reader.close();
        }
        return text.toString();
    }

    /** One clean text for the prompt: no control characters, no trailing spaces, at most one empty line. */
    static String normalize(String raw) {
        return raw.replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("[\\p{Cntrl}&&[^\n\t]]", "")
                .replaceAll("[ \t\u00A0]+\n", "\n")
                .replaceAll("\n{3,}", "\n\n")
                .strip();
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (bytes[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", e);
        }
    }
}
