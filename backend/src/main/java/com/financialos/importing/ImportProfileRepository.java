package com.financialos.importing;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportProfileRepository extends JpaRepository<ImportProfile, UUID> {
    List<ImportProfile> findAllByHouseholdIdOrderByName(UUID householdId);
    Optional<ImportProfile> findByHouseholdIdAndId(UUID householdId, UUID id);
}
