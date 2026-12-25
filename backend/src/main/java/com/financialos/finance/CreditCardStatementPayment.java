package com.financialos.finance;
import com.financialos.household.Household;
import com.financialos.identity.User;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name="credit_card_statement_payment")
public class CreditCardStatementPayment {
 @Id private UUID id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="household_id",nullable=false) private Household household;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="statement_id",nullable=false) private CreditCardStatement statement;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="transaction_id",nullable=false) private FinancialTransaction transaction;
 @Column(nullable=false,precision=19,scale=4) private BigDecimal amount;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="recorded_by",nullable=false) private User recordedBy;
 @Column(name="recorded_at",nullable=false,updatable=false) private Instant recordedAt;
 protected CreditCardStatementPayment() {}
 public CreditCardStatementPayment(Household h,CreditCardStatement s,FinancialTransaction t,BigDecimal a,User u){id=UUID.randomUUID();household=h;statement=s;transaction=t;amount=a;recordedBy=u;recordedAt=Instant.now();}
}
