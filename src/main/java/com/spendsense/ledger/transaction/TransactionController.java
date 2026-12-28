package com.spendsense.ledger.transaction;

import com.spendsense.ledger.friend.FriendService;
import com.spendsense.ledger.friend.Share;
import com.spendsense.ledger.user.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionService transactions;
    private final FriendService friends;
    private final ImportService imports;

    public TransactionController(TransactionService transactions, FriendService friends, ImportService imports) {
        this.transactions = transactions;
        this.friends = friends;
        this.imports = imports;
    }

    @GetMapping
    Page<TransactionResponse> list(@AuthenticationPrincipal CurrentUser user,
                                   @RequestParam(required = false) YearMonth month,
                                   @RequestParam(required = false) Status status,
                                   @RequestParam(required = false) Kind kind,
                                   @RequestParam(required = false) Long accountId,
                                   @RequestParam(required = false) Long categoryId, Pageable page) {
        return transactions.list(user.id(), new TransactionFilter(month, status, kind, accountId, categoryId), page);
    }

    @GetMapping("/{id}")
    TransactionDetail get(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        return transactions.get(user.id(), id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    TransactionDetail add(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody NewTransaction entry) {
        return transactions.add(user.id(), entry);
    }

    @PostMapping("/import")
    ImportResult importRows(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody ImportRequest request) {
        return imports.run(user.id(), request);
    }

    @PatchMapping("/{id}")
    TransactionDetail change(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                             @Valid @RequestBody TransactionChange change) {
        return transactions.change(user.id(), id, change);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        transactions.delete(user.id(), id);
    }

    @PutMapping("/{id}/splits")
    TransactionDetail split(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                            @RequestBody List<@NotNull @Valid Share> shares) {
        friends.replaceSplits(user.id(), id, shares);
        return transactions.get(user.id(), id);
    }
}
