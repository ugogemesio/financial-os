package com.financialos.finance;
import com.financialos.identity.User;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/households/{householdId}/card-statements")
public class CreditCardStatementController{
 private final FinancialCoreAccess access;private final CreditCardStatementService service;private final CreditCardStatementRepository repo;
 public CreditCardStatementController(FinancialCoreAccess a,CreditCardStatementService s,CreditCardStatementRepository r){access=a;service=s;repo=r;}
 @GetMapping public List<StatementResponse> list(@PathVariable UUID householdId,@RequestParam UUID accountId,@AuthenticationPrincipal UserDetails p){access.requireMember(householdId,p.getUsername(),false);return repo.findAllByHouseholdIdAndAccountIdOrderByClosingDateDesc(householdId,accountId).stream().map(StatementResponse::from).toList();}
 @PostMapping public StatementResponse create(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails p,@Valid @RequestBody CreateRequest r){User actor=access.requireMember(householdId,p.getUsername(),true);return StatementResponse.from(service.create(householdId,r.accountId(),r.periodStart(),r.periodEnd(),r.closingDate(),r.dueDate(),r.balance(),actor));}
 @PostMapping("/{statementId}/purchases/{transactionId}") public StatementResponse link(@PathVariable UUID householdId,@PathVariable UUID statementId,@PathVariable UUID transactionId,@AuthenticationPrincipal UserDetails p){User actor=access.requireMember(householdId,p.getUsername(),true);return StatementResponse.from(service.linkPurchase(householdId,statementId,transactionId,actor));}
 @PostMapping("/{statementId}/payments") public UUID pay(@PathVariable UUID householdId,@PathVariable UUID statementId,@AuthenticationPrincipal UserDetails p,@Valid @RequestBody PaymentRequest r){User actor=access.requireMember(householdId,p.getUsername(),true);return service.pay(householdId,statementId,r.bankAccountId(),r.date(),r.amount(),actor).getId();}
 public record CreateRequest(@NotNull UUID accountId,@NotNull LocalDate periodStart,@NotNull LocalDate periodEnd,@NotNull LocalDate closingDate,@NotNull LocalDate dueDate,@NotNull @DecimalMin("0") @Digits(integer=15,fraction=4) BigDecimal balance){}
 public record PaymentRequest(@NotNull UUID bankAccountId,@NotNull LocalDate date,@NotNull @DecimalMin("0.0001") @Digits(integer=15,fraction=4) BigDecimal amount){}
 public record StatementResponse(UUID id,UUID accountId,LocalDate periodStart,LocalDate periodEnd,LocalDate closingDate,LocalDate dueDate,BigDecimal balance,String currency,StatementStatus status){static StatementResponse from(CreditCardStatement s){return new StatementResponse(s.getId(),s.getAccount().getId(),s.getPeriodStart(),s.getPeriodEnd(),s.getClosingDate(),s.getDueDate(),s.getStatementBalance(),s.getCurrency(),s.getStatus());}}
}
