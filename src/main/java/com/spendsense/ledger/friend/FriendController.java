package com.spendsense.ledger.friend;

import com.spendsense.ledger.user.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class FriendController {

    record NewFriend(@NotBlank String name) {
    }

    /** Null leaves a value as it is. */
    record FriendChange(@Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") String name, Boolean active) {
    }

    private final FriendService friends;

    public FriendController(FriendService friends) {
        this.friends = friends;
    }

    @GetMapping("/friends")
    Page<FriendResponse> list(@AuthenticationPrincipal CurrentUser user, Pageable page) {
        return friends.list(user.id(), page);
    }

    @PostMapping("/friends")
    @ResponseStatus(HttpStatus.CREATED)
    FriendResponse add(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody NewFriend friend) {
        return friends.add(user.id(), friend.name());
    }

    @PatchMapping("/friends/{id}")
    FriendResponse change(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id,
                          @Valid @RequestBody FriendChange change) {
        return friends.change(user.id(), id, change.name(), change.active());
    }

    @GetMapping("/friends/{id}/history")
    Page<HistoryItem> history(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id, Pageable page) {
        return friends.history(user.id(), id, page);
    }

    @PostMapping("/settlements")
    @ResponseStatus(HttpStatus.CREATED)
    SettlementResponse settle(@AuthenticationPrincipal CurrentUser user, @Valid @RequestBody Repayment repayment) {
        return friends.settle(user.id(), repayment);
    }

    @DeleteMapping("/settlements/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void undo(@AuthenticationPrincipal CurrentUser user, @PathVariable Long id) {
        friends.undoSettlement(user.id(), id);
    }
}
