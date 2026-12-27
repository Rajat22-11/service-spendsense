package com.spendsense.ledger.account;

import com.spendsense.ledger.common.NotFoundException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

@Service
public class AccountService {

    private final AccountRepository accounts;

    public AccountService(AccountRepository accounts) {
        this.accounts = accounts;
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

    public Page<AccountResponse> list(Long userId, Pageable page) {
        return accounts.findByUserIdOrderByIdDesc(userId, PageRequest.of(page.getPageNumber(), page.getPageSize()))
                .map(AccountResponse::from);
    }

    @Transactional
    public AccountResponse rename(Long userId, Long id, String name) {
        Account account = accounts.findByIdAndUserId(id, userId).orElseThrow(NotFoundException::new);
        account.rename(name.strip());
        return AccountResponse.from(account);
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
