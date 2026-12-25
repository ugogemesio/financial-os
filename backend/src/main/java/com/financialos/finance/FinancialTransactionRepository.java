package com.financialos.finance;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FinancialTransactionRepository extends JpaRepository<FinancialTransaction, UUID> {
    List<FinancialTransaction> findAllByHouseholdIdOrderByTransactionDateDescCreatedAtDesc(UUID householdId);
    Optional<FinancialTransaction> findByHouseholdIdAndId(UUID householdId, UUID id);
    boolean existsByHouseholdIdAndAccountIdAndExternalIdNamespaceAndExternalId(
            UUID householdId, UUID accountId, String externalIdNamespace, String externalId);
    Optional<FinancialTransaction> findFirstByHouseholdIdAndAccountIdAndExternalIdNamespaceAndExternalId(
            UUID householdId, UUID accountId, String externalIdNamespace, String externalId);
    Optional<FinancialTransaction> findFirstByHouseholdIdAndAccountIdAndExternalId(
            UUID householdId, UUID accountId, String externalId);
    List<FinancialTransaction> findAllByHouseholdIdAndAccountIdAndExternalId(
            UUID householdId, UUID accountId, String externalId);
    List<FinancialTransaction> findAllByHouseholdIdAndAccountIdAndTransactionDateAndAmountAndCurrencyAndType(
            UUID householdId, UUID accountId, java.time.LocalDate transactionDate, java.math.BigDecimal amount,
            String currency, TransactionType type);

    List<FinancialTransaction> findAllByHouseholdIdAndStatusAndTypeIn(
            UUID householdId, TransactionStatus status, Collection<TransactionType> types);
}
