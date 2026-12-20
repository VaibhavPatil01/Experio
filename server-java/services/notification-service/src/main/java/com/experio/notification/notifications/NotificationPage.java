package com.experio.notification.notifications;

import java.util.List;

/** Same page shape as core-service's lists: {@code nextCursor} is null on the last page. */
public record NotificationPage(List<NotificationResponse> items, String nextCursor) {
}
