package com.financialos.finance;
import java.util.*;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface CreditCardStatementRepository extends JpaRepository<CreditCardStatement,UUID>{
 Optional<CreditCardStatement> findByHouseholdIdAndId(UUID householdId,UUID id);
 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select s from CreditCardStatement s where s.household.id=:h and s.id=:id") Optional<CreditCardStatement> findForUpdate(@Param("h") UUID householdId,@Param("id") UUID id);
 List<CreditCardStatement> findAllByHouseholdIdAndAccountIdOrderByClosingDateDesc(UUID householdId,UUID accountId);
}
