package com.shopcentral.shared.domain;

import java.util.List;
import java.util.function.Function;

/**
 * One page of a longer list. {@code page} counts from 0.
 *
 * @param totalItems how many items there are on all pages together
 */
public record PageResult<T>(List<T> items, int page, int size, long totalItems, int totalPages) {

    public static <T> PageResult<T> of(List<T> items, int page, int size, long totalItems) {
        return new PageResult<>(List.copyOf(items), page, size, totalItems, (int) ((totalItems + size - 1) / size));
    }

    /** The same page of something else: domain objects to responses. */
    public <R> PageResult<R> map(Function<T, R> mapper) {
        return new PageResult<>(items.stream().map(mapper).toList(), page, size, totalItems, totalPages);
    }
}
