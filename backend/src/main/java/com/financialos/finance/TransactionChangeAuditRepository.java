package com.financialos.finance;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TransactionChangeAuditRepository extends JpaRepository<TransactionChangeAudit, UUID> {
    List<TransactionChangeAudit> findAllByHouseholdIdAndTransactionIdOrderByChangedAtDesc(UUID householdId, UUID transactionId);
}
