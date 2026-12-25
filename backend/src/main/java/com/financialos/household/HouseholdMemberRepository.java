package com.financialos.household;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HouseholdMemberRepository extends JpaRepository<HouseholdMember, UUID> {
    @EntityGraph(attributePaths = "household")
    List<HouseholdMember> findAllByUserIdAndStatus(UUID userId, String status);

    @EntityGraph(attributePaths = "household")
    Optional<HouseholdMember> findByHouseholdIdAndUserIdAndStatus(UUID householdId, UUID userId, String status);
}
