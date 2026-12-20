package com.experio.ai.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Runs each streamed answer on its own <b>virtual thread</b> (Java 21).
 * <p>
 * An answer spends seconds mostly waiting: for Qdrant, for Gemini's next tokens, for the network.
 * A platform thread per stream would tie up a costly OS thread (and Tomcat's request threads) the
 * whole time. A virtual thread is cheap (a few KB) and is unmounted from its carrier while it blocks,
 * so thousands of open streams cost little, and the code stays plain blocking Java: a loop, try/catch,
 * JDBC, no reactive operators.
 * <p>
 * Not a bean of type Executor on purpose: that would replace Spring Boot's own task executor.
 */
@Component
class ChatStreamExecutor implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(ChatStreamExecutor.class);

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    void submit(Runnable task) {
        executor.execute(task);
    }

    /** Graceful shutdown: running answers get a few seconds to finish (and be saved). */
    @Override
    public void destroy() throws InterruptedException {
        executor.shutdown();
        if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
            log.warn("Interrupting chat streams that did not finish during shutdown");
            executor.shutdownNow();
        }
    }
}
