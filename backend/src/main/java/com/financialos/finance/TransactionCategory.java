package com.financialos.finance;

import com.financialos.household.Household;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "transaction_category")
public class TransactionCategory {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;
    @Column(nullable = false, length = 100)
    private String name;
    @Column(name = "normalized_name", nullable = false, length = 120)
    private String normalizedName;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private CategoryKind kind;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TransactionCategory() {}

    public TransactionCategory(Household household, String name, String normalizedName, CategoryKind kind) {
        this.id = UUID.randomUUID();
        this.household = household;
        this.name = name;
        this.normalizedName = normalizedName;
        this.kind = kind;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public String getName() { return name; }
    public CategoryKind getKind() { return kind; }
}
