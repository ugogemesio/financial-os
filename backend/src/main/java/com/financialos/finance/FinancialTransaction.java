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
@Table(name = "financial_transaction")
public class FinancialTransaction {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private FinancialAccount account;
    @Column(name = "transaction_date", nullable = false)
    private LocalDate transactionDate;
    @Column(name = "processed_date")
    private LocalDate processedDate;
    @Column(name = "description_original", nullable = false, columnDefinition = "text")
    private String descriptionOriginal;
    @Column(name = "description_normalized", length = 500)
    private String descriptionNormalized;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "merchant_id")
    private Merchant merchant;
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;
    @Column(name = "original_amount", nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal originalAmount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_type", nullable = false, length = 32)
    private TransactionType type;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private TransactionStatus status;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private TransactionCategory category;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private TransactionSource source;
    @Column(name = "external_id", length = 255)
    private String externalId;
    @Column(name = "external_id_namespace", length = 120)
    private String externalIdNamespace;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reversal_of_transaction_id")
    private FinancialTransaction reversalOf;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected FinancialTransaction() {}

    public FinancialTransaction(Household household, FinancialAccount account, LocalDate transactionDate,
            LocalDate processedDate, String descriptionOriginal, String descriptionNormalized, Merchant merchant,
            BigDecimal amount, String currency, TransactionType type, TransactionStatus status,
            TransactionCategory category, TransactionSource source, String externalId,
            String externalIdNamespace, FinancialTransaction reversalOf) {
        this.id = UUID.randomUUID();
        this.household = household;
        this.account = account;
        this.transactionDate = transactionDate;
        this.processedDate = processedDate;
        this.descriptionOriginal = descriptionOriginal;
        this.descriptionNormalized = descriptionNormalized;
        this.merchant = merchant;
        this.amount = amount;
        this.originalAmount = amount;
        this.currency = currency;
        this.type = type;
        this.status = status;
        this.category = category;
        this.source = source;
        this.externalId = externalId;
        this.externalIdNamespace = externalIdNamespace;
        this.reversalOf = reversalOf;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void changeCategory(TransactionCategory category) {
        this.category = category;
        this.updatedAt = Instant.now();
    }

    public void changeMerchant(Merchant merchant) {
        this.merchant = merchant;
        this.updatedAt = Instant.now();
    }

    public void changeAmount(BigDecimal amount) {
        this.amount = amount;
        this.updatedAt = Instant.now();
    }

    public void changeStatus(TransactionStatus status) {
        this.status = status;
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public FinancialAccount getAccount() { return account; }
    public LocalDate getTransactionDate() { return transactionDate; }
    public LocalDate getProcessedDate() { return processedDate; }
    public String getDescriptionOriginal() { return descriptionOriginal; }
    public String getDescriptionNormalized() { return descriptionNormalized; }
    public Merchant getMerchant() { return merchant; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getOriginalAmount() { return originalAmount; }
    public String getCurrency() { return currency; }
    public TransactionType getType() { return type; }
    public TransactionStatus getStatus() { return status; }
    public TransactionCategory getCategory() { return category; }
    public TransactionSource getSource() { return source; }
    public String getExternalId() { return externalId; }
    public String getExternalIdNamespace() { return externalIdNamespace; }
    public FinancialTransaction getReversalOf() { return reversalOf; }
}
