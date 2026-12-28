package com.springboot.api.expensetracker.community;

import java.util.List;

/**
 * One page of a deals feed. {@code nextCursor} asks for the page after this one (null on the last page): pass it back
 * as {@code cursor}. Cursor paging doesn't repeat or skip posts when new ones arrive while someone scrolls, which
 * page numbers do. {@code page} and the totals stay for callers that still page by number.
 */
public record DealFeedPage(List<DealPostResponse> content, String nextCursor, int page, int size,
                           long totalElements, int totalPages, boolean first, boolean last) {
}
