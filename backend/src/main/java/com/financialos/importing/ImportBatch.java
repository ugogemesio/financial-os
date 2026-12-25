package com.financialos.importing;

import com.financialos.finance.FinancialAccount;
import com.financialos.household.Household;
import com.financialos.identity.User;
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
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "import_batch")
public class ImportBatch {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private FinancialAccount account;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "profile_id")
    private ImportProfile profile;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by", nullable = false)
    private User uploadedBy;
    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;
    @Column(name = "file_sha256", nullable = false, length = 64)
    private String fileSha256;
    @Column(name = "parser_version", nullable = false, length = 32)
    private String parserVersion;
    @Enumerated(EnumType.STRING)
    @Column(name = "import_format", nullable = false, length = 8)
    private ImportFormat format;
    @Column(name = "snapshot_balance", precision = 19, scale = 4)
    private BigDecimal snapshotBalance;
    @Column(name = "snapshot_observed_at")
    private Instant snapshotObservedAt;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private ImportBatchStatus status;
    @Column(name = "total_rows", nullable = false)
    private int totalRows;
    @Column(name = "imported_rows", nullable = false)
    private int importedRows;
    @Column(name = "duplicate_rows", nullable = false)
    private int duplicateRows;
    @Column(name = "invalid_rows", nullable = false)
    private int invalidRows;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    protected ImportBatch() {}

    public ImportBatch(Household household, FinancialAccount account, ImportProfile profile,
            User uploadedBy, String fileName, String fileSha256, String parserVersion) {
        this(household, account, profile, uploadedBy, fileName, fileSha256, parserVersion,
                ImportFormat.CSV, null, null);
    }

    public ImportBatch(Household household, FinancialAccount account, ImportProfile profile,
            User uploadedBy, String fileName, String fileSha256, String parserVersion,
            ImportFormat format, BigDecimal snapshotBalance, Instant snapshotObservedAt) {
        this.id = UUID.randomUUID();
        this.household = household;
        this.account = account;
        this.profile = profile;
        this.uploadedBy = uploadedBy;
        this.fileName = fileName;
        this.fileSha256 = fileSha256;
        this.parserVersion = parserVersion;
        this.format = format;
        this.snapshotBalance = snapshotBalance;
        this.snapshotObservedAt = snapshotObservedAt;
        this.status = ImportBatchStatus.PREVIEWED;
        this.createdAt = Instant.now();
    }

    public void previewFinished(int totalRows, int duplicates, int invalids, boolean failed) {
        this.totalRows = totalRows;
        this.duplicateRows = duplicates;
        this.invalidRows = invalids;
        if (failed) this.status = ImportBatchStatus.FAILED;
    }

    public void confirmFinished(int imported, int duplicates, int invalids) {
        this.importedRows = imported;
        this.duplicateRows = duplicates;
        this.invalidRows = invalids;
        this.status = invalids > 0 ? ImportBatchStatus.PARTIAL : ImportBatchStatus.CONFIRMED;
        this.confirmedAt = Instant.now();
    }

    public void cancel() { this.status = ImportBatchStatus.CANCELLED; }
    public void captureSnapshotBalance(BigDecimal balance, Instant observedAt) {
        this.snapshotBalance = balance;
        this.snapshotObservedAt = observedAt;
    }

    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public FinancialAccount getAccount() { return account; }
    public ImportProfile getProfile() { return profile; }
    public User getUploadedBy() { return uploadedBy; }
    public String getFileName() { return fileName; }
    public String getFileSha256() { return fileSha256; }
    public String getParserVersion() { return parserVersion; }
    public ImportFormat getFormat() { return format; }
    public BigDecimal getSnapshotBalance() { return snapshotBalance; }
    public Instant getSnapshotObservedAt() { return snapshotObservedAt; }
    public ImportBatchStatus getStatus() { return status; }
    public int getTotalRows() { return totalRows; }
    public int getImportedRows() { return importedRows; }
    public int getDuplicateRows() { return duplicateRows; }
    public int getInvalidRows() { return invalidRows; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getConfirmedAt() { return confirmedAt; }
}
