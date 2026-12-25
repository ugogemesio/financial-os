package com.financialos.finance;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FinancialSnapshotRepository extends JpaRepository<FinancialSnapshot, UUID> {
    List<FinancialSnapshot> findAllByHouseholdIdAndAccountIdOrderByObservedAtDesc(UUID householdId, UUID accountId);
    Optional<FinancialSnapshot> findByHouseholdIdAndId(UUID householdId, UUID id);
    Optional<FinancialSnapshot> findFirstByHouseholdIdAndAccountIdAndObservedAtAndSourceAndReportedBalance(
            UUID householdId, UUID accountId, Instant observedAt, SnapshotSource source, BigDecimal reportedBalance);
}
