package com.financialos.finance;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MerchantRepository extends JpaRepository<Merchant, UUID> {
    List<Merchant> findAllByHouseholdIdOrderByName(UUID householdId);
    Optional<Merchant> findByHouseholdIdAndId(UUID householdId, UUID id);
    boolean existsByHouseholdIdAndNormalizedName(UUID householdId, String normalizedName);
}
