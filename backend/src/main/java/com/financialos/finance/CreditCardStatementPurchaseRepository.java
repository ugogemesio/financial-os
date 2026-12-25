package com.financialos.finance;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface CreditCardStatementPurchaseRepository extends JpaRepository<CreditCardStatementPurchase,UUID>{
 boolean existsByHouseholdIdAndTransactionId(UUID householdId,UUID transactionId);
 @Query("select coalesce(sum(p.transaction.amount),0) from CreditCardStatementPurchase p where p.household.id=:h and p.statement.id=:s") BigDecimal purchaseSum(@Param("h") UUID householdId,@Param("s") UUID statementId);
}
