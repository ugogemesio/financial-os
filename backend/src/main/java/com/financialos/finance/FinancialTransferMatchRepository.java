package com.financialos.finance;
import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface FinancialTransferMatchRepository extends JpaRepository<FinancialTransferMatch,UUID>{
 Optional<FinancialTransferMatch> findByHouseholdIdAndId(UUID householdId,UUID id);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select m from FinancialTransferMatch m where m.household.id=:h and m.id=:id") Optional<FinancialTransferMatch> findForUpdate(@Param("h") UUID h,@Param("id") UUID id);
 Optional<FinancialTransferMatch> findByHouseholdIdAndOutgoingIdAndIncomingId(UUID householdId,UUID outgoingId,UUID incomingId);
 List<FinancialTransferMatch> findAllByHouseholdIdAndStatusOrderByConfidenceDesc(UUID householdId,TransferMatchStatus status);
 boolean existsByHouseholdIdAndOutgoingIdAndStatus(UUID householdId,UUID outgoingId,TransferMatchStatus status);
 boolean existsByHouseholdIdAndIncomingIdAndStatus(UUID householdId,UUID incomingId,TransferMatchStatus status);
}
