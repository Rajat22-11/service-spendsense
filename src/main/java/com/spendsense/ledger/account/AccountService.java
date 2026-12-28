package com.spendsense.ledger.account;

import com.spendsense.ledger.common.ApiException;
import com.spendsense.ledger.common.Pages;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class AccountService {

    private static final String MOVEMENTS = """
            select t.account_id, sum(case when t.direction = 'CREDIT' then t.amount else -t.amount end) as movement
            from txn t join account a on a.id = t.account_id
            where t.user_id = :userId and t.status <> 'IGNORED'
                and (a.opening_date is null or t.txn_date >= a.opening_date)
            group by t.account_id""";

    private record Movement(Long accountId, BigDecimal movement) {
    }

    private final AccountRepository accounts;
    private final JdbcClient jdbc;

    public AccountService(AccountRepository accounts, JdbcClient jdbc) {
        this.accounts = accounts;
        this.jdbc = jdbc;
    }

    /**
     * The account an event belongs to, created if the event names its digits. Null when the event has no digits
     * and does not match exactly one of the user's credit cards.
     */
    @Transactional
    public Long resolve(Long userId, String bank, Instrument instrument, String last4, String cardProduct) {
        String product = blankToNull(cardProduct);
        if (blankToNull(last4) != null) {
            return accounts.findByUserIdAndBankAndInstrumentAndLast4(userId, bank, instrument, last4)
                    .orElseGet(() -> accounts.save(new Account(userId, bank, instrument, last4, product)))
                    .getId();
        }
        if (product == null) {
            return null;
        }
        List<Account> cards = accounts.findByUserIdAndInstrument(userId, Instrument.CREDIT_CARD).stream()
                .filter(card -> sameProduct(card.getCardProduct(), product))
                .toList();
        return cards.size() == 1 ? cards.getFirst().getId() : null;
    }

    @Transactional(readOnly = true)
    public Page<AccountResponse> list(Long userId, Pageable page) {
        Map<Long, BigDecimal> movements = movements(userId);
        return accounts.findByUserIdOrderByIdDesc(userId, Pages.of(page))
                .map(account -> response(account, movements));
    }

    @Transactional
    public AccountResponse add(Long userId, NewAccount account) {
        boolean cash = account.instrument() == Instrument.CASH;
        if (cash != (account.last4() == null)) {
            throw ApiException.invalid("last4", cash ? "must be left out for cash" : "is required");
        }
        return response(accounts.saveAndFlush(new Account(userId, account)), movements(userId));
    }

    @Transactional
    public AccountResponse change(Long userId, Long id, AccountChange change) {
        if (change.name() == null && change.openingBalance() == null && change.openingDate() == null) {
            throw ApiException.invalid("name", "send name, openingBalance or openingDate");
        }
        Account account = accounts.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        account.change(change);
        // The balance query reads the opening date.
        accounts.flush();
        return response(account, movements(userId));
    }

    private Map<Long, BigDecimal> movements(Long userId) {
        return jdbc.sql(MOVEMENTS).param("userId", userId).query(Movement.class).list().stream()
                .collect(Collectors.toMap(Movement::accountId, Movement::movement));
    }

    private static AccountResponse response(Account account, Map<Long, BigDecimal> movements) {
        return AccountResponse.from(account, movements.getOrDefault(account.getId(), BigDecimal.ZERO));
    }

    /** The bank writes one product both short and long, such as PIXEL and Pixel Play. */
    private static boolean sameProduct(String stored, String received) {
        if (stored == null) {
            return false;
        }
        String a = stored.toLowerCase(Locale.ROOT);
        String b = received.toLowerCase(Locale.ROOT);
        return a.startsWith(b) || b.startsWith(a);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
