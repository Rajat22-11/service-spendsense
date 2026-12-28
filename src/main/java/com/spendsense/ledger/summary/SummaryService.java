package com.spendsense.ledger.summary;

import com.spendsense.ledger.friend.FriendService;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

@Service
public class SummaryService {

    /**
     * The rows of the month with the user's own amount: expenses without friends' shares, income without linked
     * repayments. Both are summed per row before joining, so that a row with two friends counts once.
     */
    private static final String ROWS = """
            with rows as (
                select t.kind, t.direction, t.status, t.category_id, t.amount,
                       t.amount - coalesce(s.amount, 0) as own_share,
                       t.amount - coalesce(p.amount, 0) as own_income
                from txn t
                left join (select txn_id, sum(amount) as amount from split
                           where user_id = :userId group by txn_id) s on s.txn_id = t.id
                left join (select txn_id, sum(amount) as amount from settlement
                           where user_id = :userId and txn_id is not null group by txn_id) p on p.txn_id = t.id
                where t.user_id = :userId and t.status <> 'IGNORED' and t.txn_date between :from and :to)
            """;

    private record Totals(BigDecimal spent, BigDecimal refunds, BigDecimal income, BigDecimal invested,
                          long newCount) {
    }

    private final JdbcClient jdbc;
    private final FriendService friends;

    public SummaryService(JdbcClient jdbc, FriendService friends) {
        this.jdbc = jdbc;
        this.friends = friends;
    }

    @Transactional(readOnly = true)
    public Summary of(Long userId, YearMonth month) {
        Totals totals = query(userId, month, """
                select coalesce(sum(own_share) filter (where kind = 'EXPENSE'), 0) as spent,
                       coalesce(sum(amount) filter (where kind = 'REFUND'), 0) as refunds,
                       coalesce(sum(own_income) filter (where kind = 'INCOME'), 0) as income,
                       coalesce(sum(case when direction = 'DEBIT' then amount else -amount end)
                                filter (where kind = 'INVESTMENT'), 0) as invested,
                       count(*) filter (where status = 'NEW') as new_count
                from rows""").query(Totals.class).single();
        List<Summary.CategorySpend> byCategory = query(userId, month, """
                select c.id as category_id, c.name, sum(r.own_share) as spent
                from rows r left join category c on c.id = r.category_id
                where r.kind = 'EXPENSE' group by c.id, c.name
                order by spent desc, c.name""").query(Summary.CategorySpend.class).list();
        return new Summary(month, totals.spent(), totals.refunds(), totals.spent().subtract(totals.refunds()),
                totals.income(), totals.invested(), byCategory, totals.newCount(), friends.totalOwed(userId));
    }

    private JdbcClient.StatementSpec query(Long userId, YearMonth month, String select) {
        return jdbc.sql(ROWS + select).param("userId", userId)
                .param("from", month.atDay(1)).param("to", month.atEndOfMonth());
    }
}
