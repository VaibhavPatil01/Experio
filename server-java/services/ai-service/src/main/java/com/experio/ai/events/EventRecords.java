package com.experio.ai.events;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Reading core-service's Kafka records: CloudEvents headers and the aggregate-id key. */
public final class EventRecords {

    private EventRecords() {
    }

    /** The CloudEvents type, e.g. "post.published.v1"; null if the header is missing. */
    public static String type(ConsumerRecord<String, String> record) {
        Header header = record.headers().lastHeader("ce_type");
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    /**
     * The key decides the partition, and only events in the same partition are ordered. An event keyed
     * by something else than its aggregate id could overtake (or be overtaken by) that aggregate's other
     * events, so it is rejected instead of being applied in a possibly wrong order.
     */
    public static void requireKey(ConsumerRecord<String, String> record, UUID aggregateId) {
        if (!aggregateId.toString().equals(record.key())) {
            throw new InvalidEventException("Record key " + record.key() + " is not the aggregate id " + aggregateId);
        }
    }
}
