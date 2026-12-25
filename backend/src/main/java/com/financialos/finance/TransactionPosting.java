package com.financialos.finance;

import com.financialos.household.Household;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "transaction_posting")
public class TransactionPosting {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false)
    private FinancialTransaction transaction;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private FinancialAccount account;
    @Column(name = "balance_delta", nullable = false, precision = 19, scale = 4)
    private BigDecimal balanceDelta;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TransactionPosting() {}

    public TransactionPosting(Household household, FinancialTransaction transaction,
            FinancialAccount account, BigDecimal balanceDelta) {
        this.id = UUID.randomUUID();
        this.household = household;
        this.transaction = transaction;
        this.account = account;
        this.balanceDelta = balanceDelta;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public FinancialTransaction getTransaction() { return transaction; }
    public FinancialAccount getAccount() { return account; }
    public BigDecimal getBalanceDelta() { return balanceDelta; }
    public void changeBalanceDelta(BigDecimal balanceDelta) { this.balanceDelta = balanceDelta; }
}
