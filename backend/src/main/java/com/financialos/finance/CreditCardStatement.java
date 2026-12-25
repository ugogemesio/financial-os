package com.financialos.finance;

import com.financialos.household.Household;
import com.financialos.identity.User;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "credit_card_statement")
public class CreditCardStatement {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "household_id", nullable = false) private Household household;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "account_id", nullable = false) private FinancialAccount account;
    @Column(name = "period_start", nullable = false) private LocalDate periodStart;
    @Column(name = "period_end", nullable = false) private LocalDate periodEnd;
    @Column(name = "closing_date", nullable = false) private LocalDate closingDate;
    @Column(name = "due_date", nullable = false) private LocalDate dueDate;
    @Column(name = "statement_balance", nullable = false, precision = 19, scale = 4) private BigDecimal statementBalance;
    @Column(nullable = false, length = 3) private String currency;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 24) private StatementStatus status;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "created_by", nullable = false) private User createdBy;
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    protected CreditCardStatement() {}
    public CreditCardStatement(Household household, FinancialAccount account, LocalDate periodStart, LocalDate periodEnd,
            LocalDate closingDate, LocalDate dueDate, BigDecimal balance, User actor) {
        this.id = UUID.randomUUID(); this.household = household; this.account = account; this.periodStart = periodStart;
        this.periodEnd = periodEnd; this.closingDate = closingDate; this.dueDate = dueDate; this.statementBalance = balance;
        this.currency = account.getCurrency(); this.status = StatementStatus.CLOSED; this.createdBy = actor;
        this.createdAt = Instant.now(); this.updatedAt = createdAt;
    }
    public void registerPayment(BigDecimal totalPaid) { this.status = totalPaid.compareTo(statementBalance) >= 0 ? StatementStatus.PAID : StatementStatus.PARTIALLY_PAID; this.updatedAt = Instant.now(); }
    public UUID getId() { return id; } public Household getHousehold() { return household; } public FinancialAccount getAccount() { return account; }
    public LocalDate getPeriodStart() { return periodStart; } public LocalDate getPeriodEnd() { return periodEnd; } public LocalDate getClosingDate() { return closingDate; }
    public LocalDate getDueDate() { return dueDate; } public BigDecimal getStatementBalance() { return statementBalance; } public String getCurrency() { return currency; }
    public StatementStatus getStatus() { return status; }
}
