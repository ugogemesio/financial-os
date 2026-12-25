package com.financialos.importing;

import com.financialos.finance.FinancialAccount;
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
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "import_profile")
public class ImportProfile {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "household_id", nullable = false)
    private Household household;
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id")
    private FinancialAccount account;
    @Column(nullable = false, length = 120)
    private String name;
    @Column(nullable = false, length = 1)
    private String delimiter;
    @Column(name = "decimal_separator", nullable = false, length = 1)
    private String decimalSeparator;
    @Column(name = "grouping_separator", length = 1)
    private String groupingSeparator;
    @Column(name = "date_format", nullable = false, length = 64)
    private String dateFormat;
    @Enumerated(EnumType.STRING)
    @Column(name = "sign_convention", nullable = false, length = 32)
    private CsvSignConvention signConvention;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "column_mapping", nullable = false, columnDefinition = "jsonb")
    private Map<String, String> columnMapping;
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ImportProfile() {}

    public ImportProfile(Household household, FinancialAccount account, String name, String delimiter,
            String decimalSeparator, String groupingSeparator, String dateFormat,
            CsvSignConvention signConvention, Map<String, String> columnMapping) {
        this.id = UUID.randomUUID();
        this.household = household;
        this.account = account;
        this.name = name;
        this.delimiter = delimiter;
        this.decimalSeparator = decimalSeparator;
        this.groupingSeparator = groupingSeparator;
        this.dateFormat = dateFormat;
        this.signConvention = signConvention;
        this.columnMapping = Map.copyOf(columnMapping);
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public UUID getId() { return id; }
    public Household getHousehold() { return household; }
    public FinancialAccount getAccount() { return account; }
    public String getName() { return name; }
    public String getDelimiter() { return delimiter; }
    public String getDecimalSeparator() { return decimalSeparator; }
    public String getGroupingSeparator() { return groupingSeparator; }
    public String getDateFormat() { return dateFormat; }
    public CsvSignConvention getSignConvention() { return signConvention; }
    public Map<String, String> getColumnMapping() { return columnMapping; }
}
