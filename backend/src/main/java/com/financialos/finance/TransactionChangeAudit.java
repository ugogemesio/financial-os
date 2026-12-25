package com.financialos.finance;

import com.financialos.household.Household;
import com.financialos.identity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "transaction_change_audit")
public class TransactionChangeAudit {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transaction_id", nullable = false)
    private FinancialTransaction transaction;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "actor_user_id", nullable = false)
    private User actor;
    @Column(name = "field_name", nullable = false, length = 40)
    private String fieldName;
    @Column(name = "previous_value", length = 100)
    private String previousValue;
    @Column(name = "new_value", length = 100)
    private String newValue;
    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;

    protected TransactionChangeAudit() {}

    public TransactionChangeAudit(Household household, FinancialTransaction transaction, User actor,
            String fieldName, String previousValue, String newValue) {
        this.id = UUID.randomUUID();
        this.household = household;
        this.transaction = transaction;
        this.actor = actor;
        this.fieldName = fieldName;
        this.previousValue = previousValue;
        this.newValue = newValue;
        this.changedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public FinancialTransaction getTransaction() { return transaction; }
    public User getActor() { return actor; }
    public String getFieldName() { return fieldName; }
    public String getPreviousValue() { return previousValue; }
    public String getNewValue() { return newValue; }
    public Instant getChangedAt() { return changedAt; }
}
