package com.financialos.finance;

import java.util.List;
import java.util.Collection;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TransactionPostingRepository extends JpaRepository<TransactionPosting, UUID> {
    List<TransactionPosting> findAllByHouseholdIdAndTransactionId(UUID householdId, UUID transactionId);
    List<TransactionPosting> findAllByHouseholdIdAndTransactionIdIn(UUID householdId, Collection<UUID> transactionIds);
}
