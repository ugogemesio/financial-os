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
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "financial_account")
public class FinancialAccount {
    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;

    @Enumerated(EnumType.STRING)
    @Column(name = "account_type", nullable = false, length = 32)
    private FinancialAccountType type;

    @Column(name = "institution_name", length = 160)
    private String institutionName;

    @Column(name = "institution_code", length = 100)
    private String institutionCode;

    @Column(name = "custom_name", nullable = false, length = 120)
    private String customName;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "opening_balance", nullable = false, precision = 19, scale = 4)
    private BigDecimal openingBalance;

    @Column(name = "opened_on")
    private LocalDate openedOn;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private FinancialAccountStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected FinancialAccount() {}

    public FinancialAccount(Household household, FinancialAccountType type, String institutionName,
            String institutionCode, String customName, String currency, BigDecimal openingBalance,
            LocalDate openedOn) {
        this.id = UUID.randomUUID();
        this.household = household;
        this.type = type;
        this.institutionName = institutionName;
        this.institutionCode = institutionCode;
        this.customName = customName;
        this.currency = currency;
        this.openingBalance = openingBalance;
        this.openedOn = openedOn;
        this.status = FinancialAccountStatus.ACTIVE;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public FinancialAccountType getType() { return type; }
    public String getInstitutionName() { return institutionName; }
    public String getInstitutionCode() { return institutionCode; }
    public String getCustomName() { return customName; }
    public String getCurrency() { return currency; }
    public BigDecimal getOpeningBalance() { return openingBalance; }
    public LocalDate getOpenedOn() { return openedOn; }
    public FinancialAccountStatus getStatus() { return status; }
}
