package com.financialos.finance;
import com.financialos.household.HouseholdRepository;
import com.financialos.identity.User;
import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
import java.text.Normalizer;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
@Service
public class FinancialTransferService{
 private final FinancialTransactionRepository transactions;private final FinancialTransferMatchRepository matches;private final FinancialCoreService core;private final HouseholdRepository households;
 public FinancialTransferService(FinancialTransactionRepository t,FinancialTransferMatchRepository m,FinancialCoreService c,HouseholdRepository h){transactions=t;matches=m;core=c;households=h;}
 @Transactional
 public List<FinancialTransferMatch> suggest(UUID householdId){
  List<FinancialTransaction> all=transactions.findAllByHouseholdIdOrderByTransactionDateDescCreatedAtDesc(householdId).stream().filter(t->t.getStatus()==TransactionStatus.POSTED).toList();
  List<FinancialTransferMatch> result=new ArrayList<>();
  for(var out:all){if(out.getType()!=TransactionType.EXPENSE||out.getAccount().getType()==FinancialAccountType.CREDIT_CARD)continue;
   for(var in:all){if(in.getType()!=TransactionType.INCOME||in.getAccount().getId().equals(out.getAccount().getId())||!in.getCurrency().equals(out.getCurrency())||out.getAmount().compareTo(in.getAmount())!=0)continue;
    long days=Math.abs(ChronoUnit.DAYS.between(out.getTransactionDate(),in.getTransactionDate()));if(days>3)continue;
    BigDecimal similarity=similarity(out.getDescriptionNormalized(),in.getDescriptionNormalized());
    BigDecimal score=BigDecimal.ONE.subtract(BigDecimal.valueOf(days).multiply(new BigDecimal("0.1"))).multiply(new BigDecimal("0.7")).add(similarity.multiply(new BigDecimal("0.3"))).setScale(4,java.math.RoundingMode.HALF_UP);
    var existing=matches.findByHouseholdIdAndOutgoingIdAndIncomingId(householdId,out.getId(),in.getId());
    if(existing.isPresent()){result.add(existing.get());continue;}
    if(matches.existsByHouseholdIdAndOutgoingIdAndStatus(householdId,out.getId(),TransferMatchStatus.CONFIRMED)||matches.existsByHouseholdIdAndIncomingIdAndStatus(householdId,in.getId(),TransferMatchStatus.CONFIRMED))continue;
    result.add(matches.save(new FinancialTransferMatch(out.getHousehold(),out,in,score)));
   }
  }return result;
 }
 @Transactional
 public FinancialTransferMatch confirm(UUID householdId,UUID matchId,User actor){
  var match=matches.findForUpdate(householdId,matchId).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
  if(match.getStatus()==TransferMatchStatus.CONFIRMED)return match;
  if(match.getStatus()!=TransferMatchStatus.SUGGESTED||match.getOutgoing().getStatus()!=TransactionStatus.POSTED||match.getIncoming().getStatus()!=TransactionStatus.POSTED)
   throw new ResponseStatusException(HttpStatus.CONFLICT,"Transfer suggestion is no longer confirmable");
  var out=match.getOutgoing();var in=match.getIncoming();
  if(out.getAmount().compareTo(in.getAmount())!=0||out.getAccount().getId().equals(in.getAccount().getId())||!out.getCurrency().equals(in.getCurrency()))throw new ResponseStatusException(HttpStatus.CONFLICT,"Transactions no longer match");
  core.voidForTransferMatch(householdId,out.getId(),actor);core.voidForTransferMatch(householdId,in.getId(),actor);
  var transfer=core.createTransaction(householdId,new FinancialCoreService.TransactionCommand(out.getAccount().getId(),
   out.getTransactionDate().isAfter(in.getTransactionDate())?out.getTransactionDate():in.getTransactionDate(),null,
   "Transferência própria confirmada: "+out.getDescriptionOriginal(),"transferencia propria",null,out.getAmount(),out.getCurrency(),TransactionType.INTERNAL_TRANSFER,
   TransactionStatus.POSTED,null,TransactionSource.MANUAL,null,null,null,List.of(new FinancialCoreService.PostingCommand(out.getAccount().getId(),out.getAmount().negate()),new FinancialCoreService.PostingCommand(in.getAccount().getId(),in.getAmount()))));
  match.confirm(transfer,actor);return match;
 }
 @Transactional public FinancialTransferMatch reject(UUID h,UUID id){var match=matches.findForUpdate(h,id).orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));match.reject();return match;}
 private BigDecimal similarity(String a,String b){Set<String>x=tokens(a),y=tokens(b);if(x.isEmpty()||y.isEmpty())return BigDecimal.ZERO;Set<String> both=new HashSet<>(x);both.retainAll(y);Set<String> either=new HashSet<>(x);either.addAll(y);return BigDecimal.valueOf((double)both.size()/either.size());}
 private Set<String> tokens(String text){if(text==null)return Set.of();return Arrays.stream(Normalizer.normalize(text,Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+" )).filter(s->s.length()>2&&!Set.of("pix","ted","transferencia").contains(s)).collect(Collectors.toSet());}
}
