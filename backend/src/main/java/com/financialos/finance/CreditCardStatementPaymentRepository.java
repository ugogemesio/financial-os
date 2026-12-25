package com.financialos.finance;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
public interface CreditCardStatementPaymentRepository extends JpaRepository<CreditCardStatementPayment,UUID>{
 boolean existsByHouseholdIdAndTransactionId(UUID householdId,UUID transactionId);
 @Query("select coalesce(sum(p.amount),0) from CreditCardStatementPayment p where p.household.id=:h and p.statement.id=:s") BigDecimal paymentSum(@Param("h") UUID householdId,@Param("s") UUID statementId);
}
