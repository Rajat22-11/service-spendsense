package com.spendsense.ledger.account;

import com.spendsense.ledger.user.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    Page<AccountResponse> list(@AuthenticationPrincipal CurrentUser user, Pageable page) {
        return accounts.list(user.id(), page);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    AccountResponse add(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody NewAccount account) {
        return accounts.add(user.id(), account);
    }

    @PatchMapping("/{id}")
    AccountResponse change(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                           @Valid @RequestBody AccountChange change) {
        return accounts.change(user.id(), id, change);
    }
}
