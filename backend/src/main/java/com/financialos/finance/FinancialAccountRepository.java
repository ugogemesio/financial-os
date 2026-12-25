package com.financialos.finance;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FinancialAccountRepository extends JpaRepository<FinancialAccount, UUID> {
    List<FinancialAccount> findAllByHouseholdIdOrderByCustomName(UUID householdId);
    Optional<FinancialAccount> findByHouseholdIdAndId(UUID householdId, UUID id);

    @Query("select coalesce(sum(p.balanceDelta), 0) from TransactionPosting p " +
            "where p.household.id = :householdId and p.account.id = :accountId " +
            "and p.transaction.status = com.financialos.finance.TransactionStatus.POSTED")
    java.math.BigDecimal sumPostedBalanceDeltas(@Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId);
}
