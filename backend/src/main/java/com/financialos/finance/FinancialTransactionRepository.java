package com.financialos.finance;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FinancialTransactionRepository extends JpaRepository<FinancialTransaction, UUID> {
    List<FinancialTransaction> findAllByHouseholdIdOrderByTransactionDateDescCreatedAtDesc(UUID householdId);
    Optional<FinancialTransaction> findByHouseholdIdAndId(UUID householdId, UUID id);
    boolean existsByHouseholdIdAndAccountIdAndExternalIdNamespaceAndExternalId(
            UUID householdId, UUID accountId, String externalIdNamespace, String externalId);

    @Query("select coalesce(sum(case when t.type in " +
            "(com.financialos.finance.TransactionType.REFUND, com.financialos.finance.TransactionType.REVERSAL) " +
            "then -t.amount else t.amount end), 0) from FinancialTransaction t " +
            "where t.household.id = :householdId and t.status = com.financialos.finance.TransactionStatus.POSTED " +
            "and t.type in (com.financialos.finance.TransactionType.EXPENSE, " +
            "com.financialos.finance.TransactionType.CARD_PURCHASE, com.financialos.finance.TransactionType.REFUND, " +
            "com.financialos.finance.TransactionType.REVERSAL)")
    BigDecimal sumNetPostedExpenses(@Param("householdId") UUID householdId);
}
