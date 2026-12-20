package com.experio.ai.chat;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/** Once a day: conversations in the bin for longer than the retention period are deleted for good. */
@Component
class ChatBinPurger {

    private static final Logger log = LoggerFactory.getLogger(ChatBinPurger.class);

    private final ChatSessionRepository sessions;
    private final Clock clock;

    ChatBinPurger(ChatSessionRepository sessions, Clock clock) {
        this.sessions = sessions;
        this.clock = clock;
    }

    /** A single DELETE: safe if several instances run it at the same time. */
    @Scheduled(cron = "${experio.ai.chat.bin-purge-cron:0 30 3 * * *}", zone = "UTC")
    int purge() {
        int purged = sessions.purgeDeletedBefore(clock.instant().minus(ChatSessionService.BIN_RETENTION));
        if (purged > 0) {
            log.info("Purged {} conversations deleted more than {} ago", purged, ChatSessionService.BIN_RETENTION);
        }
        return purged;
    }
}
