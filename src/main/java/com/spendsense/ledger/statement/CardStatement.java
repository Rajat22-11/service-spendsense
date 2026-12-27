package com.spendsense.ledger.statement;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;

/** What a card bill says. It moves no money. */
@Entity
@Getter
public class CardStatement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    private String dedupeKey;
    private Long accountId;
    private String cardProduct;
    private String period;
    private BigDecimal totalDue;
    private BigDecimal minimumDue;
    private LocalDate dueDate;

    protected CardStatement() {
    }

    public CardStatement(Long userId, String dedupeKey, Long accountId, String cardProduct, String period,
                         BigDecimal totalDue, BigDecimal minimumDue, LocalDate dueDate) {
        this.userId = userId;
        this.dedupeKey = dedupeKey;
        this.accountId = accountId;
        this.cardProduct = cardProduct;
        this.period = period;
        this.totalDue = totalDue;
        this.minimumDue = minimumDue;
        this.dueDate = dueDate;
    }
}
