package com.experio.core.common.pagination;

import java.util.List;

/**
 * One page of a keyset-paginated list.
 *
 * @param items      the page content
 * @param nextCursor opaque token for the next page, or null when this is the last page
 */
public record CursorPage<T>(List<T> items, String nextCursor) {
}
