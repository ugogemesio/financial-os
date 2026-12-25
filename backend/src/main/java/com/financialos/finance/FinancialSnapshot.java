package com.financialos.finance;

import com.financialos.household.Household;
import com.financialos.identity.User;
import com.financialos.importing.ImportBatch;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "financial_snapshot")
public class FinancialSnapshot {
    @Id private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private FinancialAccount account;
    @Column(name = "observed_at", nullable = false)
    private Instant observedAt;
    @Column(name = "reported_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal reportedBalance;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SnapshotSource source;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "import_batch_id")
    private ImportBatch importBatch;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private User createdBy;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected FinancialSnapshot() {}

    public FinancialSnapshot(Household household, FinancialAccount account, Instant observedAt,
            BigDecimal reportedBalance, SnapshotSource source, ImportBatch importBatch, User createdBy) {
        this.id = UUID.randomUUID(); this.household = household; this.account = account;
        this.observedAt = observedAt; this.reportedBalance = reportedBalance; this.source = source;
        this.importBatch = importBatch; this.createdBy = createdBy; this.createdAt = Instant.now();
    }
    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public FinancialAccount getAccount() { return account; }
    public Instant getObservedAt() { return observedAt; }
    public BigDecimal getReportedBalance() { return reportedBalance; }
    public SnapshotSource getSource() { return source; }
    public ImportBatch getImportBatch() { return importBatch; }
    public User getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
