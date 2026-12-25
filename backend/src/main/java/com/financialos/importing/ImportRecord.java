package com.financialos.importing;

import com.financialos.finance.FinancialTransaction;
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
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "import_record")
public class ImportRecord {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "batch_id", nullable = false)
    private ImportBatch batch;
    @Column(name = "row_number", nullable = false)
    private int rowNumber;
    @Column(name = "raw_record", nullable = false, columnDefinition = "text")
    private String rawRecord;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_fields", nullable = false, columnDefinition = "jsonb")
    private Map<String, String> rawFields;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "interpreted_fields", nullable = false, columnDefinition = "jsonb")
    private Map<String, String> interpretedFields;
    @Column(name = "row_fingerprint", length = 64)
    private String rowFingerprint;
    @Enumerated(EnumType.STRING)
    @Column(name = "record_status", nullable = false, length = 32)
    private ImportRecordStatus status;
    @Column(name = "transaction_date")
    private LocalDate transactionDate;
    @Column(name = "processed_date")
    private LocalDate processedDate;
    @Column(name = "description_original", columnDefinition = "text")
    private String descriptionOriginal;
    @Column(precision = 19, scale = 4)
    private BigDecimal amount;
    @Column(length = 3)
    private String currency;
    @Column(name = "transaction_type", length = 32)
    private String transactionType;
    @Column(name = "external_id", length = 255)
    private String externalId;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "duplicate_candidate_transaction_id")
    private FinancialTransaction duplicateCandidate;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "financial_transaction_id")
    private FinancialTransaction transaction;
    @Column(name = "error_code", length = 64)
    private String errorCode;
    @Column(name = "error_message", length = 500)
    private String errorMessage;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ImportRecord() {}

    public ImportRecord(Household household, ImportBatch batch, int rowNumber, String rawRecord,
            Map<String, String> rawFields, Map<String, String> interpretedFields, String rowFingerprint,
            ImportRecordStatus status, LocalDate transactionDate, LocalDate processedDate,
            String descriptionOriginal, BigDecimal amount, String currency, String transactionType,
            String externalId, FinancialTransaction duplicateCandidate, String errorCode, String errorMessage) {
        this.id = UUID.randomUUID();
        this.household = household;
        this.batch = batch;
        this.rowNumber = rowNumber;
        this.rawRecord = rawRecord;
        this.rawFields = Map.copyOf(rawFields);
        this.interpretedFields = Map.copyOf(interpretedFields);
        this.rowFingerprint = rowFingerprint;
        this.status = status;
        this.transactionDate = transactionDate;
        this.processedDate = processedDate;
        this.descriptionOriginal = descriptionOriginal;
        this.amount = amount;
        this.currency = currency;
        this.transactionType = transactionType;
        this.externalId = externalId;
        this.duplicateCandidate = duplicateCandidate;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.createdAt = Instant.now();
    }

    public void markImported(FinancialTransaction transaction) {
        this.status = ImportRecordStatus.IMPORTED;
        this.transaction = transaction;
        this.duplicateCandidate = null;
        this.errorCode = null;
        this.errorMessage = null;
    }
    public void markDuplicate(FinancialTransaction transaction) {
        this.status = ImportRecordStatus.DUPLICATE;
        this.transaction = transaction;
        this.duplicateCandidate = transaction;
    }
    public void markInvalid(String code, String message) {
        this.status = ImportRecordStatus.INVALID;
        this.errorCode = code;
        this.errorMessage = message;
    }

    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public ImportBatch getBatch() { return batch; }
    public int getRowNumber() { return rowNumber; }
    public String getRawRecord() { return rawRecord; }
    public Map<String, String> getRawFields() { return rawFields; }
    public Map<String, String> getInterpretedFields() { return interpretedFields; }
    public String getRowFingerprint() { return rowFingerprint; }
    public ImportRecordStatus getStatus() { return status; }
    public LocalDate getTransactionDate() { return transactionDate; }
    public LocalDate getProcessedDate() { return processedDate; }
    public String getDescriptionOriginal() { return descriptionOriginal; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public String getTransactionType() { return transactionType; }
    public String getExternalId() { return externalId; }
    public FinancialTransaction getDuplicateCandidate() { return duplicateCandidate; }
    public FinancialTransaction getTransaction() { return transaction; }
    public String getErrorCode() { return errorCode; }
    public String getErrorMessage() { return errorMessage; }
    public Instant getCreatedAt() { return createdAt; }
}
