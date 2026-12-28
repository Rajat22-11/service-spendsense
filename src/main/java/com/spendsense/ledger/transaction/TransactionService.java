package com.spendsense.ledger.transaction;

import com.spendsense.ledger.account.AccountRepository;
import com.spendsense.ledger.category.CategoryRepository;
import com.spendsense.ledger.common.ApiException;
import com.spendsense.ledger.common.ErrorCode;
import com.spendsense.ledger.common.Money;
import com.spendsense.ledger.common.Pages;
import com.spendsense.ledger.friend.Settlement;
import com.spendsense.ledger.friend.SettlementRepository;
import com.spendsense.ledger.friend.SplitRepository;
import com.spendsense.ledger.friend.SplitResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Service
public class TransactionService {

    private final TransactionRepository transactions;
    private final AccountRepository accounts;
    private final CategoryRepository categories;
    private final SplitRepository splits;
    private final SettlementRepository settlements;

    public TransactionService(TransactionRepository transactions, AccountRepository accounts,
                              CategoryRepository categories, SplitRepository splits,
                              SettlementRepository settlements) {
        this.transactions = transactions;
        this.accounts = accounts;
        this.categories = categories;
        this.splits = splits;
        this.settlements = settlements;
    }

    public boolean isStored(Long userId, String dedupeKey) {
        return transactions.existsByUserIdAndDedupeKey(userId, dedupeKey);
    }

    @Transactional
    public void storeBankRow(Long userId, BankTransaction bank) {
        Transaction row = new Transaction(userId, bank);
        row.setCategoryId(suggestedCategory(userId, bank.counterpartyVpa(), bank.counterpartyName()));
        transactions.save(row);
    }

    public Page<TransactionResponse> list(Long userId, TransactionFilter filter, Pageable page) {
        Specification<Transaction> matches = (row, query, cb) -> cb.equal(row.get("userId"), userId);
        if (filter.month() != null) {
            matches = matches.and((row, query, cb) -> cb.between(row.get("txnDate"),
                    filter.month().atDay(1), filter.month().atEndOfMonth()));
        }
        matches = matches.and(equalTo("status", filter.status())).and(equalTo("kind", filter.kind()))
                .and(equalTo("accountId", filter.accountId())).and(equalTo("categoryId", filter.categoryId()));
        return transactions.findAll(matches, Pages.of(page,
                Sort.by("txnDate", "id").descending())).map(TransactionResponse::from);
    }

    @Transactional(readOnly = true)
    public TransactionDetail get(Long userId, Long id) {
        return detail(transactions.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound));
    }

    @Transactional
    public TransactionDetail add(Long userId, NewTransaction entry) {
        requireOwned(userId, entry.accountId(), entry.categoryId());
        requireFit(entry.kind(), entry.direction());
        Transaction row = new Transaction(userId, entry);
        if (row.getCategoryId() == null) {
            row.setCategoryId(suggestedCategory(userId, entry.counterpartyVpa(), entry.counterpartyName()));
        }
        return detail(transactions.saveAndFlush(row));
    }

    @Transactional
    public TransactionDetail change(Long userId, Long id, TransactionChange change) {
        Transaction row = lock(userId, id);
        if (change.version() != row.getVersion()) {
            throw new ApiException(ErrorCode.STALE_VERSION);
        }
        if (row.getSource() == Source.BANK && change.changesFacts()) {
            throw new ApiException(ErrorCode.BANK_FACT_READ_ONLY);
        }
        if (change.status() == Status.NEW) {
            throw new ApiException(ErrorCode.INVALID_STATUS);
        }
        requireOwned(userId, change.accountId(), change.categoryId());
        BigDecimal shared = splits.sumOf(userId, id);
        BigDecimal settled = settledOn(userId, id);

        row.apply(change);

        if (shared.signum() > 0 && (row.getKind() != Kind.EXPENSE || row.getAmount().compareTo(shared) < 0)) {
            throw new ApiException(ErrorCode.ROW_IS_SPLIT);
        }
        if (settled.signum() > 0
                && (row.getDirection() != Direction.CREDIT || row.getAmount().compareTo(settled) < 0)) {
            throw new ApiException(ErrorCode.ROW_HAS_REPAYMENTS);
        }
        requireFit(row.getKind(), row.getDirection());
        return detail(transactions.saveAndFlush(row));
    }

    @Transactional
    public void delete(Long userId, Long id) {
        Transaction row = lock(userId, id);
        if (row.getSource() == Source.BANK) {
            throw new ApiException(ErrorCode.BANK_ROW_NOT_DELETABLE);
        }
        if (settledOn(userId, id).signum() > 0) {
            throw new ApiException(ErrorCode.ROW_HAS_REPAYMENTS);
        }
        transactions.delete(row);
    }

    private Transaction lock(Long userId, Long id) {
        return transactions.lockByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
    }

    private TransactionDetail detail(Transaction row) {
        List<SplitResponse> shares = splits.sharesOf(row.getUserId(), row.getId());
        BigDecimal shared = Money.sum(shares.stream().map(SplitResponse::amount));
        return new TransactionDetail(TransactionResponse.from(row), shares, row.getAmount().subtract(shared));
    }

    private BigDecimal settledOn(Long userId, Long id) {
        return Money.sum(settlements.findByUserIdAndTxnId(userId, id).stream().map(Settlement::getAmount));
    }

    private void requireOwned(Long userId, Long accountId, Long categoryId) {
        if (accountId != null && !accounts.existsByIdAndUserId(accountId, userId)
                || categoryId != null && !categories.existsByIdAndUserId(categoryId, userId)) {
            throw ApiException.notFound();
        }
    }

    private static void requireFit(Kind kind, Direction direction) {
        if (!kind.allows(direction)) {
            throw new ApiException(ErrorCode.KIND_DIRECTION_MISMATCH, kind + " does not fit a " + direction);
        }
    }

    private static Specification<Transaction> equalTo(String field, Object value) {
        return (row, query, cb) -> value == null ? null : cb.equal(row.get(field), value);
    }

    /** The category of the latest reviewed row with the same VPA, or else with the same name. */
    private Long suggestedCategory(Long userId, String vpa, String name) {
        Optional<Transaction> match = Optional.empty();
        // Different people can share a masked VPA such as ****0000@okbank.
        if (vpa != null && !vpa.contains("*")) {
            match = transactions.findFirstByUserIdAndStatusAndCounterpartyVpaOrderByTxnDateDescIdDesc(
                    userId, Status.REVIEWED, vpa);
        }
        if (match.isEmpty() && name != null) {
            match = transactions.findFirstByUserIdAndStatusAndCounterpartyNameOrderByTxnDateDescIdDesc(
                    userId, Status.REVIEWED, name);
        }
        return match.map(Transaction::getCategoryId).orElse(null);
    }
}
