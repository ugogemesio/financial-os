package com.financialos.finance;
import com.financialos.identity.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/households/{householdId}/transfer-matches")
public class FinancialTransferController{
 private final FinancialCoreAccess access;private final FinancialTransferService service;private final FinancialTransferMatchRepository repo;
 public FinancialTransferController(FinancialCoreAccess a,FinancialTransferService s,FinancialTransferMatchRepository r){access=a;service=s;repo=r;}
 @PostMapping("/suggest") public List<Response> suggest(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails p){access.requireMember(householdId,p.getUsername(),true);return service.suggest(householdId).stream().map(Response::from).toList();}
 @GetMapping public List<Response> list(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails p){access.requireMember(householdId,p.getUsername(),false);return repo.findAllByHouseholdIdAndStatusOrderByConfidenceDesc(householdId,TransferMatchStatus.SUGGESTED).stream().map(Response::from).toList();}
 @PostMapping("/{matchId}/confirm") public Response confirm(@PathVariable UUID householdId,@PathVariable UUID matchId,@AuthenticationPrincipal UserDetails p){User actor=access.requireMember(householdId,p.getUsername(),true);return Response.from(service.confirm(householdId,matchId,actor));}
 @PostMapping("/{matchId}/reject") public Response reject(@PathVariable UUID householdId,@PathVariable UUID matchId,@AuthenticationPrincipal UserDetails p){access.requireMember(householdId,p.getUsername(),true);return Response.from(service.reject(householdId,matchId));}
 public record Response(UUID id,UUID outgoingTransactionId,UUID incomingTransactionId,BigDecimal confidence,TransferMatchStatus status,UUID transferTransactionId,LocalDate outgoingDate,LocalDate incomingDate,BigDecimal amount){static Response from(FinancialTransferMatch m){return new Response(m.getId(),m.getOutgoing().getId(),m.getIncoming().getId(),m.getConfidence(),m.getStatus(),m.getTransfer()==null?null:m.getTransfer().getId(),m.getOutgoing().getTransactionDate(),m.getIncoming().getTransactionDate(),m.getOutgoing().getAmount());}}
}
