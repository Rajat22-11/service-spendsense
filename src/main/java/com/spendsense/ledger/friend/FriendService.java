package com.spendsense.ledger.friend;

import com.spendsense.ledger.common.ConflictException;
import com.spendsense.ledger.common.NotFoundException;
import com.spendsense.ledger.transaction.Direction;
import com.spendsense.ledger.transaction.Kind;
import com.spendsense.ledger.transaction.Transaction;
import com.spendsense.ledger.transaction.TransactionRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class FriendService {

    private static final String BALANCES = """
            select f.id, f.name, f.active,
                   coalesce((select sum(s.amount) from split s
                             where s.user_id = f.user_id and s.friend_id = f.id), 0)
                 - coalesce((select sum(p.amount) from settlement p
                             where p.user_id = f.user_id and p.friend_id = f.id), 0) as balance
            from friend f where f.user_id = :userId""";

    private static final String HISTORY = """
            from (select 'SHARE' as type, s.id, s.txn_id, t.txn_date as date, s.amount,
                         coalesce(t.note, t.counterparty_name) as note
                  from split s join txn t on t.id = s.txn_id
                  where s.user_id = :userId and s.friend_id = :friendId
                  union all
                  select 'SETTLEMENT', p.id, p.txn_id, p.settled_on, p.amount, p.note
                  from settlement p where p.user_id = :userId and p.friend_id = :friendId) h""";

    private final FriendRepository friends;
    private final SplitRepository splits;
    private final SettlementRepository settlements;
    private final TransactionRepository transactions;
    private final JdbcClient jdbc;

    public FriendService(FriendRepository friends, SplitRepository splits, SettlementRepository settlements,
                         TransactionRepository transactions, JdbcClient jdbc) {
        this.friends = friends;
        this.splits = splits;
        this.settlements = settlements;
        this.transactions = transactions;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Page<FriendResponse> list(Long userId, Pageable page) {
        List<FriendResponse> found = jdbc.sql(BALANCES + " order by f.id desc limit :size offset :offset")
                .param("userId", userId).param("size", page.getPageSize()).param("offset", page.getOffset())
                .query(FriendResponse.class).list();
        long total = jdbc.sql("select count(*) from friend where user_id = :userId").param("userId", userId)
                .query(Long.class).single();
        return new PageImpl<>(found, page, total);
    }

    /** What all friends together owe now. Friends the user owes do not reduce it. */
    public BigDecimal totalOwed(Long userId) {
        return jdbc.sql("select coalesce(sum(balance), 0) from (" + BALANCES + ") b where balance > 0")
                .param("userId", userId).query(BigDecimal.class).single();
    }

    @Transactional
    public FriendResponse add(Long userId, String name) {
        return withBalance(friends.saveAndFlush(new Friend(userId, name.strip())));
    }

    /** Null leaves a value as it is. */
    @Transactional
    public FriendResponse change(Long userId, Long id, String name, Boolean active) {
        Friend friend = friends.findByIdAndUserId(id, userId).orElseThrow(NotFoundException::new);
        if (name != null) {
            friend.rename(name.strip());
        }
        if (active != null) {
            friend.setActive(active);
        }
        return withBalance(friends.saveAndFlush(friend));
    }

    @Transactional(readOnly = true)
    public Page<HistoryItem> history(Long userId, Long friendId, Pageable page) {
        requireFriend(userId, friendId);
        List<HistoryItem> found = jdbc.sql("select * " + HISTORY
                        + " order by date desc, type, id desc limit :size offset :offset")
                .param("userId", userId).param("friendId", friendId)
                .param("size", page.getPageSize()).param("offset", page.getOffset())
                .query(HistoryItem.class).list();
        long total = jdbc.sql("select count(*) " + HISTORY).param("userId", userId).param("friendId", friendId)
                .query(Long.class).single();
        return new PageImpl<>(found, page, total);
    }

    /** Replaces every share of an expense. What is left is the user's own share. */
    @Transactional
    public void replaceSplits(Long userId, Long txnId, List<Share> shares) {
        Set<Long> friendIds = shares.stream().map(Share::friendId).collect(Collectors.toSet());
        if (friendIds.size() < shares.size()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each friend can have one share");
        }
        Transaction row = lock(userId, txnId);
        if (friends.countByUserIdAndIdIn(userId, friendIds) < friendIds.size()) {
            throw new NotFoundException();
        }
        if (row.getKind() != Kind.EXPENSE) {
            throw new ConflictException("Only an expense can be split");
        }
        BigDecimal sum = shares.stream().map(Share::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (sum.compareTo(row.getAmount()) > 0) {
            throw new ConflictException("The shares are more than the amount");
        }
        splits.deleteSharesOf(userId, txnId);
        splits.saveAll(shares.stream()
                .map(share -> new Split(userId, txnId, share.friendId(), share.amount())).toList());
    }

    @Transactional
    public SettlementResponse settle(Long userId, Repayment repayment) {
        requireFriend(userId, repayment.friendId());
        if (repayment.txnId() != null) {
            link(userId, repayment);
        }
        return SettlementResponse.from(settlements.saveAndFlush(new Settlement(userId, repayment)));
    }

    @Transactional
    public void undoSettlement(Long userId, Long id) {
        settlements.delete(settlements.findByIdAndUserId(id, userId).orElseThrow(NotFoundException::new));
    }

    private void link(Long userId, Repayment repayment) {
        Transaction row = lock(userId, repayment.txnId());
        if (row.getDirection() != Direction.CREDIT) {
            throw new ConflictException("A repayment can only be linked to a credit");
        }
        List<Settlement> linked = settlements.findByUserIdAndTxnId(userId, row.getId());
        if (linked.stream().anyMatch(other -> other.getFriendId().equals(repayment.friendId()))) {
            throw new ConflictException("This friend is already linked to the row");
        }
        BigDecimal sum = linked.stream().map(Settlement::getAmount).reduce(repayment.amount(), BigDecimal::add);
        if (sum.compareTo(row.getAmount()) > 0) {
            throw new ConflictException("The linked repayments are more than the amount");
        }
        row.markReviewed();
    }

    private Transaction lock(Long userId, Long txnId) {
        return transactions.lockByIdAndUserId(txnId, userId).orElseThrow(NotFoundException::new);
    }

    private void requireFriend(Long userId, Long friendId) {
        if (!friends.existsByIdAndUserId(friendId, userId)) {
            throw new NotFoundException();
        }
    }

    private FriendResponse withBalance(Friend friend) {
        return jdbc.sql(BALANCES + " and f.id = :id").param("userId", friend.getUserId()).param("id", friend.getId())
                .query(FriendResponse.class).single();
    }
}
