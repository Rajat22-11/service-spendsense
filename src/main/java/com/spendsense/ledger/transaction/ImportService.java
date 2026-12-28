package com.spendsense.ledger.transaction;

import com.spendsense.ledger.common.ApiException;
import com.spendsense.ledger.common.ErrorCode;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.stream.Collectors;

/** Stores earlier records in bulk, leaving out what the user already has. */
@Service
public class ImportService {

    /** What the bank and the user's records are compared by. */
    private record Payment(LocalDate date, BigDecimal amount, Direction direction) {
        static Payment of(LocalDate date, BigDecimal amount, Direction direction) {
            return new Payment(date, amount.setScale(2), direction);
        }
    }

    private final TransactionRepository transactions;
    private final JdbcClient jdbc;

    public ImportService(TransactionRepository transactions, JdbcClient jdbc) {
        this.transactions = transactions;
        this.jdbc = jdbc;
    }

    /** Stores every new row or, when one is not valid, none. */
    @Transactional
    public ImportResult run(Long userId, ImportRequest request) {
        List<ImportRow> rows = request.rows();
        check(userId, rows);
        boolean dryRun = Boolean.TRUE.equals(request.dryRun());

        Map<String, Long> imported = transactions.findByUserIdAndSource(userId, Source.IMPORT).stream()
                .collect(Collectors.toMap(Transaction::getDedupeKey, Transaction::getId));
        List<Transaction> bankRows = bankRows(userId, rows);
        Map<Payment, Queue<Long>> unused = new HashMap<>();
        for (Transaction bank : bankRows) {
            unused.computeIfAbsent(Payment.of(bank.getTxnDate(), bank.getAmount(), bank.getDirection()),
                    key -> new ArrayDeque<>()).add(bank.getId());
        }

        List<ImportResult.Row> outcomes = new ArrayList<>(rows.size());
        Set<Long> matched = new HashSet<>();
        for (ImportRow row : rows) {
            Long stored = imported.get(row.dedupeKey());
            if (stored != null) {
                outcomes.add(new ImportResult.Row(row.importKey(), ImportResult.Outcome.ALREADY_IMPORTED, stored));
                continue;
            }
            Queue<Long> same = unused.get(Payment.of(row.txnDate(), row.amount(), row.direction()));
            Long bank = same == null ? null : same.poll();
            if (bank != null) {
                matched.add(bank);
                outcomes.add(new ImportResult.Row(row.importKey(), ImportResult.Outcome.MATCHED_BANK_ROW, bank));
                continue;
            }
            Long id = dryRun ? null : transactions.save(new Transaction(userId, row)).getId();
            outcomes.add(new ImportResult.Row(row.importKey(), ImportResult.Outcome.IMPORTED, id));
        }

        return new ImportResult(count(outcomes, ImportResult.Outcome.IMPORTED),
                count(outcomes, ImportResult.Outcome.ALREADY_IMPORTED),
                count(outcomes, ImportResult.Outcome.MATCHED_BANK_ROW), outcomes,
                bankRows.stream().map(Transaction::getId).filter(id -> !matched.contains(id)).toList());
    }

    /** Every row is checked before the first one is stored. */
    private void check(Long userId, List<ImportRow> rows) {
        Set<Long> accounts = ids("select id from account where user_id = :userId", userId);
        Set<Long> categories = ids("select id from category where user_id = :userId", userId);
        Set<String> keys = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            ImportRow row = rows.get(i);
            if (row.accountId() != null && !accounts.contains(row.accountId())
                    || row.categoryId() != null && !categories.contains(row.categoryId())) {
                throw ApiException.notFound();
            }
            if (!row.kind().allows(row.direction())) {
                throw ApiException.invalid(ErrorCode.KIND_DIRECTION_MISMATCH, "rows[" + i + "].kind",
                        row.kind() + " does not fit a " + row.direction());
            }
            if (!keys.add(row.importKey())) {
                throw ApiException.invalid("rows[" + i + "].importKey", "is used by an earlier row");
            }
        }
    }

    private Set<Long> ids(String sql, Long userId) {
        return jdbc.sql(sql).param("userId", userId).query(Long.class).set();
    }

    /** The bank rows dated within the range of the imported ones, oldest first. */
    private List<Transaction> bankRows(Long userId, List<ImportRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        LocalDate from = rows.stream().map(ImportRow::txnDate).min(Comparator.naturalOrder()).orElseThrow();
        LocalDate to = rows.stream().map(ImportRow::txnDate).max(Comparator.naturalOrder()).orElseThrow();
        return transactions.findByUserIdAndSource(userId, Source.BANK).stream()
                .filter(row -> !row.getTxnDate().isBefore(from) && !row.getTxnDate().isAfter(to))
                .sorted(Comparator.comparing(Transaction::getTxnDate).thenComparing(Transaction::getId))
                .toList();
    }

    private static long count(List<ImportResult.Row> rows, ImportResult.Outcome outcome) {
        return rows.stream().filter(row -> row.outcome() == outcome).count();
    }
}
