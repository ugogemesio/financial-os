package com.financialos.finance;

import com.financialos.household.Household;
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
@Table(name = "merchant")
public class Merchant {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;
    @Column(nullable = false, length = 160)
    private String name;
    @Column(name = "normalized_name", nullable = false, length = 180)
    private String normalizedName;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected Merchant() {}

    public Merchant(Household household, String name, String normalizedName) {
        this.id = UUID.randomUUID();
        this.household = household;
        this.name = name;
        this.normalizedName = normalizedName;
        this.createdAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public String getName() { return name; }
}
