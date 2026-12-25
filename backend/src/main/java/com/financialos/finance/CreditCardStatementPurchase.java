package com.financialos.finance;
import com.financialos.household.Household;
import com.financialos.identity.User;
import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name="credit_card_statement_purchase")
public class CreditCardStatementPurchase {
 @Id private UUID id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="household_id",nullable=false) private Household household;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="statement_id",nullable=false) private CreditCardStatement statement;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="transaction_id",nullable=false) private FinancialTransaction transaction;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="linked_by",nullable=false) private User linkedBy;
 @Column(name="linked_at",nullable=false,updatable=false) private Instant linkedAt;
 protected CreditCardStatementPurchase() {}
 public CreditCardStatementPurchase(Household h,CreditCardStatement s,FinancialTransaction t,User u){id=UUID.randomUUID();household=h;statement=s;transaction=t;linkedBy=u;linkedAt=Instant.now();}
}
