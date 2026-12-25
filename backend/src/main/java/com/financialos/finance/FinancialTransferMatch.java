package com.financialos.finance;
import com.financialos.household.Household;
import com.financialos.identity.User;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
@Entity @Table(name="financial_transfer_match")
public class FinancialTransferMatch{
 @Id private UUID id;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="household_id",nullable=false) private Household household;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="outgoing_transaction_id",nullable=false) private FinancialTransaction outgoing;
 @ManyToOne(fetch=FetchType.LAZY,optional=false) @JoinColumn(name="incoming_transaction_id",nullable=false) private FinancialTransaction incoming;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="transfer_transaction_id") private FinancialTransaction transfer;
 @Column(nullable=false,precision=5,scale=4) private BigDecimal confidence;
 @Enumerated(EnumType.STRING) @Column(nullable=false,length=16) private TransferMatchStatus status;
 @Column(name="created_at",nullable=false,updatable=false) private Instant createdAt;
 @Column(name="confirmed_at") private Instant confirmedAt;
 @ManyToOne(fetch=FetchType.LAZY) @JoinColumn(name="confirmed_by") private User confirmedBy;
 protected FinancialTransferMatch(){}
 public FinancialTransferMatch(Household h,FinancialTransaction out,FinancialTransaction in,BigDecimal score){id=UUID.randomUUID();household=h;outgoing=out;incoming=in;confidence=score;status=TransferMatchStatus.SUGGESTED;createdAt=Instant.now();}
 public void confirm(FinancialTransaction t,User u){transfer=t;confirmedBy=u;confirmedAt=Instant.now();status=TransferMatchStatus.CONFIRMED;}
 public void reject(){if(status==TransferMatchStatus.CONFIRMED)throw new IllegalStateException();status=TransferMatchStatus.REJECTED;}
 public UUID getId(){return id;} public FinancialTransaction getOutgoing(){return outgoing;} public FinancialTransaction getIncoming(){return incoming;} public FinancialTransaction getTransfer(){return transfer;} public BigDecimal getConfidence(){return confidence;} public TransferMatchStatus getStatus(){return status;}
}
