package com.financialos.finance;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TransactionCategoryRepository extends JpaRepository<TransactionCategory, UUID> {
    List<TransactionCategory> findAllByHouseholdIdOrderByName(UUID householdId);
    Optional<TransactionCategory> findByHouseholdIdAndId(UUID householdId, UUID id);
    boolean existsByHouseholdIdAndNormalizedName(UUID householdId, String normalizedName);
}
