package com.experio.ai.resume;

import com.experio.ai.quota.AiQuota;
import com.experio.ai.quota.QuotaReservation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Takes analyses from the queue (the {@code resume_analyses} table) and runs them in the background.
 * <ul>
 *   <li><b>Bounded concurrency:</b> at most {@code worker-concurrency} analyses at once per instance,
 *       however many are uploaded. Extra jobs simply wait in the queue: Gemini's rate limit is never
 *       hit by a burst of uploads, and memory stays flat.</li>
 *   <li><b>Lease:</b> a claimed job belongs to its worker until {@code lease_until}. If the instance
 *       dies (crash, redeploy), the lease runs out and any instance claims the job again.</li>
 *   <li><b>Retries:</b> a failed attempt goes back to the queue until {@code max-attempts}; then the
 *       analysis is FAILED and its quota use is refunded.</li>
 *   <li><b>Fencing:</b> every save checks the attempt number, so a slow old attempt can never overwrite
 *       the result of a newer one.</li>
 * </ul>
 */
@Component
class ResumeAnalysisWorker implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(ResumeAnalysisWorker.class);

    private final ResumeAnalysisRepository repository;
    private final ResumeAnalyzer analyzer;
    private final AiQuota quota;
    private final ResumeProperties properties;
    private final Clock clock;
    private final Semaphore slots;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    ResumeAnalysisWorker(ResumeAnalysisRepository repository, ResumeAnalyzer analyzer, AiQuota quota,
                         ResumeProperties properties, Clock clock) {
        this.repository = repository;
        this.analyzer = analyzer;
        this.quota = quota;
        this.properties = properties;
        this.clock = clock;
        this.slots = new Semaphore(properties.workerConcurrency());
    }

    @Scheduled(fixedDelayString = "${experio.ai.resume.poll-interval}")
    void poll() {
        try {
            Instant now = clock.instant();
            for (ResumeAnalysis abandoned : repository.failAbandoned(properties.maxAttempts(), now)) {
                log.warn("Analysis {} abandoned after {} attempts", abandoned.id(), abandoned.attempts());
                refund(abandoned);
            }

            int free = slots.availablePermits();
            if (free == 0) {
                return;
            }
            List<ResumeAnalysis> jobs = repository.claim(free, properties.maxAttempts(), now, now.plus(properties.lease()));
            for (ResumeAnalysis job : jobs) {
                slots.acquireUninterruptibly(); // never blocks: only this single poller takes permits
                executor.execute(() -> {
                    try {
                        process(job);
                    } finally {
                        slots.release();
                    }
                });
            }
        } catch (RuntimeException e) {
            // The database may be down for a moment; the next poll simply tries again
            log.warn("Polling the resume analysis queue failed: {}", e.getMessage());
        }
    }

    private void process(ResumeAnalysis job) {
        long start = System.nanoTime();
        try {
            ResumeAnalyzer.Result result = withTimeout(job);
            if (repository.complete(job.id(), job.attempts(), result.report(), result.citedPosts(), result.model(),
                    result.promptTokens(), result.completionTokens(), clock.instant())) {
                log.info("Analysis {} completed in {} ms (attempt {}, {} cited posts)", job.id(),
                        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start), job.attempts(), result.citedPosts().size());
            } else {
                log.warn("Analysis {} attempt {} finished after losing its lease; result dropped", job.id(), job.attempts());
            }
        } catch (ResumeReport.InvalidReportException e) {
            failed(job, ResumeAnalysis.ErrorCode.INVALID_AI_OUTPUT, e);
        } catch (RuntimeException e) {
            failed(job, ResumeAnalysis.ErrorCode.AI_UNAVAILABLE, e);
        }
    }

    /** The model call gets a deadline: a hanging call must free its slot long before the lease expires. */
    private ResumeAnalyzer.Result withTimeout(ResumeAnalysis job) {
        Future<ResumeAnalyzer.Result> future = executor.submit(() -> analyzer.analyze(job));
        try {
            return future.get(properties.callTimeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            throw new IllegalStateException("The analysis took longer than " + properties.callTimeout(), e);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted", e);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof RuntimeException runtime ? runtime : new IllegalStateException(e.getCause());
        }
    }

    private void failed(ResumeAnalysis job, ResumeAnalysis.ErrorCode code, RuntimeException e) {
        Instant now = clock.instant();
        if (job.attempts() < properties.maxAttempts()) {
            log.warn("Analysis {} attempt {} failed ({}), will retry: {}", job.id(), job.attempts(), code, e.getMessage());
            repository.retryLater(job.id(), job.attempts(), code, now, now.plus(properties.retryDelay()));
        } else if (repository.fail(job.id(), job.attempts(), code, now)) {
            log.warn("Analysis {} failed after {} attempts ({}): {}", job.id(), job.attempts(), code, e.getMessage());
            refund(job);
        }
    }

    /** The user paid one quota use for a report they never got. */
    private void refund(ResumeAnalysis job) {
        if (job.quotaKey() != null) {
            quota.release(new QuotaReservation(job.quotaKey(), 0));
        }
    }

    /** Running analyses get a moment to finish; anything cut off is retried later thanks to its lease. */
    @Override
    public void destroy() throws InterruptedException {
        executor.shutdown();
        if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
            executor.shutdownNow();
        }
    }
}
