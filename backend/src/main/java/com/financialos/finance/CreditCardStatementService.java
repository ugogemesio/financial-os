package com.financialos.finance;

import com.financialos.household.HouseholdRepository;
import com.financialos.identity.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CreditCardStatementService {
 private final CreditCardStatementRepository statements; private final CreditCardStatementPurchaseRepository purchases;
 private final CreditCardStatementPaymentRepository payments; private final FinancialAccountRepository accounts;
 private final FinancialTransactionRepository transactions; private final HouseholdRepository households; private final FinancialCoreService core;
 public CreditCardStatementService(CreditCardStatementRepository s,CreditCardStatementPurchaseRepository p,CreditCardStatementPaymentRepository pay,
   FinancialAccountRepository a,FinancialTransactionRepository t,HouseholdRepository h,FinancialCoreService c){statements=s;purchases=p;payments=pay;accounts=a;transactions=t;households=h;core=c;}
 @Transactional
 public CreditCardStatement create(UUID householdId,UUID accountId,LocalDate start,LocalDate end,LocalDate closing,LocalDate due,BigDecimal balance,User actor){
  var account=accounts.findByHouseholdIdAndIdForUpdate(householdId,accountId).orElseThrow(()->missing());
  if(account.getStatus()!=FinancialAccountStatus.ACTIVE||account.getType()!=FinancialAccountType.CREDIT_CARD||start==null||end==null||closing==null||due==null||balance==null||
    start.isAfter(end)||!end.equals(closing)||!due.isAfter(closing)||balance.signum()<0||!fitsNumeric(balance))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid card statement cycle or balance");
  return statements.save(new CreditCardStatement(account.getHousehold(),account,start,end,closing,due,balance,actor));
 }
 @Transactional
 public CreditCardStatement linkPurchase(UUID householdId,UUID statementId,UUID transactionId,User actor){
  var statement=statements.findForUpdate(householdId,statementId).orElseThrow(()->missing());
  var tx=transactions.findByHouseholdIdAndId(householdId,transactionId).orElseThrow(()->missing());
  if(tx.getAccount().getId().equals(statement.getAccount().getId())==false||tx.getType()!=TransactionType.CARD_PURCHASE||
    tx.getStatus()!=TransactionStatus.POSTED||tx.getTransactionDate().isBefore(statement.getPeriodStart())||tx.getTransactionDate().isAfter(statement.getPeriodEnd()))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Purchase does not belong to this card statement period");
  if(purchases.existsByHouseholdIdAndTransactionId(householdId,transactionId))throw new ResponseStatusException(HttpStatus.CONFLICT,"Purchase already linked");
  BigDecimal current=purchases.purchaseSum(householdId,statementId);
  if(current.add(tx.getAmount()).compareTo(statement.getStatementBalance())>0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Linked purchases exceed statement balance");
  purchases.save(new CreditCardStatementPurchase(statement.getHousehold(),statement,tx,actor));return statement;
 }
 @Transactional
 public FinancialTransaction pay(UUID householdId,UUID statementId,UUID bankAccountId,LocalDate date,BigDecimal amount,User actor){
  var statement=statements.findForUpdate(householdId,statementId).orElseThrow(()->missing());
  var bank=accounts.findByHouseholdIdAndIdForUpdate(householdId,bankAccountId).orElseThrow(()->missing());
  if(bank.getType()==FinancialAccountType.CREDIT_CARD||!bank.getCurrency().equals(statement.getCurrency())||date==null||amount==null||amount.signum()<=0||!fitsNumeric(amount))
   throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid card payment");
  BigDecimal paid=payments.paymentSum(householdId,statementId);
  if(paid.add(amount).compareTo(statement.getStatementBalance())>0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Payment exceeds remaining statement balance");
  var tx=core.createTransaction(householdId,new FinancialCoreService.TransactionCommand(bankAccountId,date,null,
   "Pagamento fatura cartão " + statement.getClosingDate(),"pagamento fatura cartao",null,amount,statement.getCurrency(),TransactionType.CARD_BILL_PAYMENT,
   TransactionStatus.POSTED,null,TransactionSource.MANUAL,null,null,null,java.util.List.of(
    new FinancialCoreService.PostingCommand(bankAccountId,amount.negate()),new FinancialCoreService.PostingCommand(statement.getAccount().getId(),amount.negate()))));
  payments.save(new CreditCardStatementPayment(statement.getHousehold(),statement,tx,amount,actor));
  statement.registerPayment(paid.add(amount));return tx;
 }
 private ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND);}
 private boolean fitsNumeric(BigDecimal value){return value.scale()<=4&&(long)value.precision()-value.scale()<=15;}
}
