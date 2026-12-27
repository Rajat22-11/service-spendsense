package com.spendsense.ledger.account;

import com.spendsense.ledger.user.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    record Rename(@NotBlank String name) {
    }

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @GetMapping
    Page<AccountResponse> list(@AuthenticationPrincipal CurrentUser user, Pageable page) {
        return accounts.list(user.id(), page);
    }

    @PatchMapping("/{id}")
    AccountResponse rename(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                           @Valid @RequestBody Rename change) {
        return accounts.rename(user.id(), id, change.name());
    }
}
