package com.experio.ai.resume;

import com.experio.ai.privacy.DeletedUsers;
import com.experio.ai.quota.AiFeature;
import com.experio.ai.quota.AiQuota;
import com.experio.ai.quota.QuotaReservation;
import com.experio.ai.web.Cursors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Service;
import org.springframework.web.ErrorResponseException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Accepting analyses (quick, inside the request) and reading them. The slow part runs in
 * {@link ResumeAnalysisWorker}.
 */
@Service
class ResumeAnalysisService {

    static final int DEFAULT_PAGE_SIZE = 20;

    private final ResumeAnalysisRepository repository;
    private final ResumeTextExtractor extractor;
    private final AiQuota quota;
    private final ResumeProperties properties;
    private final DeletedUsers deletedUsers;
    private final Clock clock;

    ResumeAnalysisService(ResumeAnalysisRepository repository, ResumeTextExtractor extractor, AiQuota quota,
                          ResumeProperties properties, DeletedUsers deletedUsers, Clock clock) {
        this.repository = repository;
        this.extractor = extractor;
        this.quota = quota;
        this.properties = properties;
        this.deletedUsers = deletedUsers;
        this.clock = clock;
    }

    /**
     * @param reused true when an identical analysis (finished recently, or still running) was returned
     *               instead of starting a new one
     */
    record Submission(ResumeAnalysis analysis, boolean reused) {
    }

    record Target(String role, String company, String jobDescription) {

        /** Blank optional fields mean "not given", so "" and absent produce the same fingerprint. */
        Target normalized() {
            return new Target(role.strip(), blankToNull(company), blankToNull(jobDescription));
        }
    }

    /** Order matters: a bad file costs nothing (no quota), a repeated request costs nothing either. */
    Submission submit(UUID userId, String fileName, byte[] file, Target target) {
        if (file.length == 0) {
            throw ResumeFileException.unreadable("The file is empty.");
        }
        ResumeTextExtractor.ExtractedResume resume = extractor.extract(file);
        return start(userId, safeFileName(fileName), resume.sha256(), resume.text(), target.normalized());
    }

    /** The same resume (its stored text) against another target, without uploading it again. */
    Submission reanalyze(UUID userId, UUID analysisId, Target target) {
        ResumeAnalysis previous = get(userId, analysisId);
        return start(userId, previous.fileName(), previous.resumeSha256(), previous.resumeText(), target.normalized());
    }

    private Submission start(UUID userId, String fileName, String resumeSha256, String resumeText, Target target) {
        deletedUsers.requireActive(userId); // an erased account must not start collecting data again
        String fingerprint = fingerprint(resumeSha256, target);
        Instant now = clock.instant();
        var reusable = repository.findReusable(userId, fingerprint, now.minus(properties.reuseWindow()));
        if (reusable.isPresent()) {
            return new Submission(reusable.get(), true);
        }

        QuotaReservation reservation = quota.reserve(userId, AiFeature.RESUME);
        ResumeAnalysis analysis = new ResumeAnalysis(UUID.randomUUID(), userId, ResumeAnalysis.Status.PENDING,
                fileName, resumeSha256, resumeText, target.role(), target.company(), target.jobDescription(),
                fingerprint, null, List.of(), null, 0, null, reservation.key(), now, now, null);
        try {
            repository.insert(analysis);
            return new Submission(analysis, false);
        } catch (DuplicateKeyException e) {
            // Lost the race against an identical request that started a job a moment earlier: use that one
            quota.release(reservation);
            return repository.findReusable(userId, fingerprint, now.minus(properties.reuseWindow()))
                    .map(existing -> new Submission(existing, true))
                    .orElseThrow(() -> e);
        } catch (RuntimeException e) {
            quota.release(reservation);
            throw e;
        }
    }

    ResumeAnalysis get(UUID userId, UUID analysisId) {
        return repository.findOwned(analysisId, userId).orElseThrow(ResumeAnalysisService::notFound);
    }

    ResumeResponses.Page list(UUID userId, Integer limit, String cursor) {
        int size = limit == null ? DEFAULT_PAGE_SIZE : limit;
        HistoryCursor after = Cursors.decode(cursor, 2, parts -> new HistoryCursor(Instant.parse(parts[0]), UUID.fromString(parts[1])));
        List<ResumeAnalysis> rows = repository.page(userId,
                after == null ? null : after.createdAt(), after == null ? null : after.id(), size + 1);
        boolean more = rows.size() > size;
        List<ResumeAnalysis> page = more ? rows.subList(0, size) : rows;
        return new ResumeResponses.Page(page.stream().map(ResumeResponses.Summary::from).toList(),
                more ? Cursors.encode(page.getLast().createdAt() + "|" + page.getLast().id()) : null);
    }

    /** Keyset position in the history: opaque Base64 of {@code createdAt|id}. */
    private record HistoryCursor(Instant createdAt, UUID id) {
    }

    void delete(UUID userId, UUID analysisId) {
        if (!repository.delete(analysisId, userId)) {
            throw notFound();
        }
    }

    /** Same resume bytes + same target (case-insensitive role/company) = same analysis. */
    static String fingerprint(String resumeSha256, Target target) {
        String canonical = resumeSha256 + "\n" + target.role().toLowerCase(Locale.ROOT)
                + "\n" + (target.company() == null ? "" : target.company().toLowerCase(Locale.ROOT))
                + "\n" + (target.jobDescription() == null ? "" : target.jobDescription());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", e);
        }
    }

    /** Only the last path segment, printable, and short: the name is shown back in the UI. */
    private static String safeFileName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String base = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1)
                .replaceAll("[\\p{Cntrl}]", "").strip();
        return base.isEmpty() ? null : base.substring(0, Math.min(base.length(), 255));
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }

    /** A failed analysis, once more, with the same resume and target (and a new quota use). */
    Submission retry(UUID userId, UUID analysisId) {
        ResumeAnalysis failed = get(userId, analysisId);
        if (failed.status() != ResumeAnalysis.Status.FAILED) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Only a failed analysis can be retried.");
            problem.setTitle("Conflict");
            problem.setProperty("code", "RESUME_ANALYSIS_NOT_FAILED");
            throw new ErrorResponseException(HttpStatus.CONFLICT, problem, null);
        }
        return reanalyze(userId, analysisId, new Target(failed.targetRole(), failed.targetCompany(), failed.jobDescription()));
    }

    private static ErrorResponseException notFound() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, "This analysis does not exist.");
        problem.setTitle("Not found");
        problem.setProperty("code", "RESUME_ANALYSIS_NOT_FOUND");
        return new ErrorResponseException(HttpStatus.NOT_FOUND, problem, null);
    }
}
