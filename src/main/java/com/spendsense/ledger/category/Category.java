package com.spendsense.ledger.category;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.Getter;

import java.util.List;
import java.util.stream.Stream;

@Entity
@Getter
public class Category {

    private static final List<String> DEFAULT_EXPENSE = List.of("Food & Dining", "Groceries", "Transportation",
            "Housing", "Utilities", "Healthcare", "Shopping", "Entertainment", "Education", "Personal Care",
            "Insurance", "Subscriptions", "Travel", "Taxes", "Donations & Charity", "Other Expenses");
    private static final List<String> DEFAULT_INCOME = List.of("Salary & Wages", "Business Income", "Investments",
            "Gifts Received", "Other Income");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long userId;
    private String name;
    @Enumerated(EnumType.STRING)
    private CategoryKind kind;

    protected Category() {
    }

    Category(Long userId, String name, CategoryKind kind) {
        this.userId = userId;
        this.name = name;
        this.kind = kind;
    }

    /** Every user gets their own copy, so that renaming one affects nobody else. */
    public static List<Category> defaultsFor(Long userId) {
        return Stream.concat(
                DEFAULT_EXPENSE.stream().map(name -> new Category(userId, name, CategoryKind.EXPENSE)),
                DEFAULT_INCOME.stream().map(name -> new Category(userId, name, CategoryKind.INCOME))).toList();
    }

    void rename(String name) {
        this.name = name;
    }
}
