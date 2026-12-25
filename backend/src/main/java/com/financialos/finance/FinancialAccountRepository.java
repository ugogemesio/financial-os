package com.financialos.finance;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FinancialAccountRepository extends JpaRepository<FinancialAccount, UUID> {
    List<FinancialAccount> findAllByHouseholdIdOrderByCustomName(UUID householdId);
    Optional<FinancialAccount> findByHouseholdIdAndId(UUID householdId, UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from FinancialAccount a where a.household.id = :householdId and a.id = :accountId")
    Optional<FinancialAccount> findByHouseholdIdAndIdForUpdate(@Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId);

    @Query("select coalesce(sum(p.balanceDelta), 0) from TransactionPosting p " +
            "where p.household.id = :householdId and p.account.id = :accountId " +
            "and p.transaction.status = com.financialos.finance.TransactionStatus.POSTED")
    java.math.BigDecimal sumPostedBalanceDeltas(@Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId);

    @Query("select coalesce(sum(p.balanceDelta), 0) from TransactionPosting p " +
            "where p.household.id = :householdId and p.account.id = :accountId " +
            "and p.transaction.status = com.financialos.finance.TransactionStatus.POSTED " +
            "and p.transaction.transactionDate <= :asOfDate")
    java.math.BigDecimal sumPostedBalanceDeltasThroughDate(@Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId, @Param("asOfDate") java.time.LocalDate asOfDate);
}
