package com.spendsense.ledger.transaction;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/** {@code dryRun} reports the outcome of every row and stores nothing. */
public record ImportRequest(Boolean dryRun,
                            @NotNull @Size(max = 5000) List<@NotNull @Valid ImportRow> rows) {
}
