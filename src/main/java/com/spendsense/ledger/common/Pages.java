package com.spendsense.ledger.common;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** The page a client asked for. A sort it sends is dropped: the service decides the order. */
public final class Pages {

    private Pages() {
    }

    /** For queries that state their own order. */
    public static PageRequest of(Pageable page) {
        return PageRequest.of(page.getPageNumber(), page.getPageSize());
    }

    public static PageRequest of(Pageable page, Sort order) {
        return PageRequest.of(page.getPageNumber(), page.getPageSize(), order);
    }
}
