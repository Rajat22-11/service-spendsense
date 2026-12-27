package com.spendsense.ledger.user;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** For admins only. */
@RestController
@RequestMapping("/api/admin/mailboxes")
public class MailboxController {

    record MailboxMapping(@NotNull Long userId, @NotBlank String mailboxId) {
    }

    record MailboxResponse(Long id, Long userId, String mailboxId) {
        static MailboxResponse from(Mailbox mailbox) {
            return new MailboxResponse(mailbox.getId(), mailbox.getUserId(), mailbox.getMailboxId());
        }
    }

    private final UserService users;

    public MailboxController(UserService users) {
        this.users = users;
    }

    @GetMapping
    Page<MailboxResponse> list(Pageable page) {
        return users.listMailboxes(page).map(MailboxResponse::from);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    MailboxResponse map(@Valid @RequestBody MailboxMapping mapping) {
        return MailboxResponse.from(users.mapMailbox(mapping.userId(), mapping.mailboxId()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unmap(@PathVariable Long id) {
        users.unmapMailbox(id);
    }
}
