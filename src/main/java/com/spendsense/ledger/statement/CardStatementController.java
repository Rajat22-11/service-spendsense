package com.spendsense.ledger.statement;

import com.spendsense.ledger.user.CurrentUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;

@RestController
@RequestMapping("/api/statements")
public class CardStatementController {

    record StatementResponse(Long id, Long accountId, String cardProduct, String period, BigDecimal totalDue,
                             BigDecimal minimumDue, LocalDate dueDate) {
        static StatementResponse from(CardStatement statement) {
            return new StatementResponse(statement.getId(), statement.getAccountId(), statement.getCardProduct(),
                    statement.getPeriod(), statement.getTotalDue(), statement.getMinimumDue(),
                    statement.getDueDate());
        }
    }

    private final CardStatementRepository statements;

    public CardStatementController(CardStatementRepository statements) {
        this.statements = statements;
    }

    @GetMapping
    Page<StatementResponse> list(@AuthenticationPrincipal CurrentUser user, Pageable page) {
        return statements.findByUserIdOrderByPeriodDescIdDesc(user.id(),
                PageRequest.of(page.getPageNumber(), page.getPageSize())).map(StatementResponse::from);
    }
}
