package com.financialos.finance;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DashboardService {
    private static final ZoneId BUSINESS_ZONE=ZoneId.of("America/Sao_Paulo");
    private static final BigDecimal ZERO=BigDecimal.ZERO;
    private final DashboardReadRepository read;
    public DashboardService(DashboardReadRepository read){this.read=read;}

    @Transactional(readOnly=true)
    public Summary summary(UUID householdId,LocalDate requestedStart,LocalDate requestedEnd){
        Period p=period(requestedStart,requestedEnd); LocalDate previousEnd=p.start().minusDays(1);
        long days=ChronoUnit.DAYS.between(p.start(),p.end())+1; LocalDate previousStart=previousEnd.minusDays(days-1);
        List<DashboardReadRepository.AccountBalance> accountRows=read.accountBalances(householdId);
        Map<String,DashboardReadRepository.MovementTotals> current=read.movementTotals(householdId,p.start(),p.end());
        Map<String,DashboardReadRepository.MovementTotals> previous=read.movementTotals(householdId,previousStart,previousEnd);
        Map<String,BigDecimal> accountBalances=new LinkedHashMap<>(), rawCardBalances=new LinkedHashMap<>(), cardDebts=new LinkedHashMap<>();
        Set<String> currencies=new LinkedHashSet<>();
        for(var a:accountRows){currencies.add(a.currency());
            if("CREDIT_CARD".equals(a.type())){rawCardBalances.merge(a.currency(),a.calculatedBalance(),BigDecimal::add);cardDebts.merge(a.currency(),a.calculatedBalance().max(ZERO),BigDecimal::add);}
            else if(!"CLOSED".equals(a.status()))accountBalances.merge(a.currency(),a.calculatedBalance(),BigDecimal::add);
        }
        currencies.addAll(current.keySet());currencies.addAll(previous.keySet());
        List<CurrencySummary> totals=new ArrayList<>();List<PeriodComparison> comparisons=new ArrayList<>();
        for(String c:currencies){var now=current.get(c);var before=previous.get(c);BigDecimal income=now==null?ZERO:now.income();BigDecimal expenses=now==null?ZERO:now.expenses();
            BigDecimal oldNet=before==null?ZERO:before.net();BigDecimal net=income.subtract(expenses);BigDecimal account=accountBalances.getOrDefault(c,ZERO);
            BigDecimal rawDebt=rawCardBalances.getOrDefault(c,ZERO);BigDecimal debt=cardDebts.getOrDefault(c,ZERO);
            totals.add(new CurrencySummary(c,account,debt,account.subtract(rawDebt),income,expenses,net));
            BigDecimal change=net.subtract(oldNet);BigDecimal pct=oldNet.signum()==0?null:change.multiply(new BigDecimal("100")).divide(oldNet.abs(),2,RoundingMode.HALF_UP);
            comparisons.add(new PeriodComparison(c,net,oldNet,change,pct));
        }
        return new Summary(p.start(),p.end(),previousStart,previousEnd,totals,
                accountRows.stream().filter(a->"ACTIVE".equals(a.status())).count(),comparisons);
    }

    @Transactional(readOnly=true)
    public List<AccountSummary> accounts(UUID householdId){return read.accountBalances(householdId).stream().map(a->new AccountSummary(
            a.id(),a.name(),a.type(),a.institutionName(),a.currency(),a.openingBalance(),a.calculatedBalance(),a.status(),a.lastTransactionDate())).toList();}

    @Transactional(readOnly=true)
    public CashFlow cashFlow(UUID householdId,LocalDate requestedStart,LocalDate requestedEnd,CashFlowGrouping grouping){
        Period p=period(requestedStart,requestedEnd);List<CashFlowInterval> intervals=read.cashFlow(householdId,p.start(),p.end(),grouping.name()).stream()
                .map(b->new CashFlowInterval(b.periodStart(),b.currency(),b.income(),b.expenses(),b.net())).toList();
        return new CashFlow(p.start(),p.end(),grouping,intervals);
    }

    @Transactional(readOnly=true)
    public List<MonthlyEvolution> monthlyEvolution(UUID householdId){
        LocalDate today=today();YearMonth current=YearMonth.from(today);LocalDate queryStart=current.minusMonths(12).atDay(1);
        Map<String,Map<YearMonth,DashboardReadRepository.PeriodTotals>> byCurrency=new LinkedHashMap<>();
        for(var row:read.monthlyTotals(householdId,queryStart,today()))byCurrency.computeIfAbsent(row.currency(),k->new LinkedHashMap<>()).put(YearMonth.from(row.periodStart()),row);
        for(var a:read.accountBalances(householdId))byCurrency.computeIfAbsent(a.currency(),k->new LinkedHashMap<>());
        List<MonthlyEvolution> out=new ArrayList<>();
        for(var currency:byCurrency.entrySet())for(int i=11;i>=0;i--){YearMonth month=current.minusMonths(i);var row=currency.getValue().get(month);var prev=currency.getValue().get(month.minusMonths(1));
            BigDecimal income=row==null?ZERO:row.income(),expenses=row==null?ZERO:row.expenses(),net=income.subtract(expenses),previousNet=prev==null?ZERO:prev.income().subtract(prev.expenses());
            BigDecimal percent=previousNet.signum()==0?null:net.subtract(previousNet).multiply(new BigDecimal("100")).divide(previousNet.abs(),2,RoundingMode.HALF_UP);
            out.add(new MonthlyEvolution(month.atDay(1),currency.getKey(),income,expenses,net,percent));}
        return out;
    }

    @Transactional(readOnly=true)
    public List<ExpenseCategory> expensesByCategory(UUID householdId,LocalDate requestedStart,LocalDate requestedEnd){
        Period p=period(requestedStart,requestedEnd);var data=read.expensesByCategory(householdId,p.start(),p.end());Map<String,BigDecimal> sums=new LinkedHashMap<>();
        data.forEach(x->sums.merge(x.currency(),x.amount(),BigDecimal::add));List<ExpenseCategory> out=new ArrayList<>();
        for(var row:data){BigDecimal total=sums.getOrDefault(row.currency(),ZERO);BigDecimal pct=total.signum()==0?null:row.amount().multiply(new BigDecimal("100")).divide(total,2,RoundingMode.HALF_UP);
            out.add(new ExpenseCategory(row.categoryId(),row.categoryName(),row.currency(),row.amount(),row.transactionCount(),pct));}
        return out;
    }

    @Transactional(readOnly=true)
    public PageResult<RecentTransaction> recent(UUID householdId,UUID accountId,UUID categoryId,TransactionType type,
            LocalDate start,LocalDate end,int page,int size,String sort,String direction){
        if(page<0||size<1||size>100)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"page must be >= 0 and size must be between 1 and 100");
        if(start!=null&&end!=null&&start.isAfter(end))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"startDate must be on or before endDate");
        if(sort!=null&&!List.of("date","amount").contains(sort))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"sort must be date or amount");
        if(direction!=null&&!List.of("asc","desc").contains(direction.toLowerCase()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"direction must be asc or desc");
        String actualSort=sort==null?"date":sort;String actualDirection=direction==null?"desc":direction;
        long total=read.countRecent(householdId,accountId,categoryId,type==null?null:type.name(),start,end);
        List<RecentTransaction> items=read.recentTransactions(householdId,accountId,categoryId,type==null?null:type.name(),start,end,page,size,actualSort,actualDirection)
                .stream().map(r->new RecentTransaction(r.id(),r.description(),r.merchant(),r.category(),r.categoryId(),r.accountId(),r.accountName(),r.amount(),r.currency(),r.date(),r.type(),r.status())).toList();
        return new PageResult<>(items,page,size,total,(int)Math.ceil((double)total/size));
    }

    @Transactional(readOnly=true)
    public List<CreditCardSummary> creditCards(UUID householdId){
        Map<UUID,DashboardReadRepository.AccountBalance> cards=new LinkedHashMap<>();
        for(var a:read.accountBalances(householdId))if("CREDIT_CARD".equals(a.type()))cards.put(a.id(),a);
        Map<UUID,List<StatementSummary>> statementMap=new LinkedHashMap<>();Map<UUID,BigDecimal> outstanding=new LinkedHashMap<>();
        for(var s:read.statementBalances(householdId)){var dto=new StatementSummary(s.statementId(),s.periodStart(),s.periodEnd(),s.closingDate(),s.dueDate(),s.currency(),s.statementBalance(),s.paidAmount(),s.remaining(),s.status());
            statementMap.computeIfAbsent(s.accountId(),k->new ArrayList<>()).add(dto);outstanding.merge(s.accountId(),s.remaining(),BigDecimal::add);}
        List<CreditCardSummary> out=new ArrayList<>();
        for(var a:cards.values()){BigDecimal raw=a.calculatedBalance();BigDecimal dueSoon=statementMap.getOrDefault(a.id(),List.of()).stream().filter(s->!s.dueDate().isBefore(today())).map(StatementSummary::remaining).reduce(ZERO,BigDecimal::add);
            BigDecimal unbilled=raw.subtract(outstanding.getOrDefault(a.id(),ZERO)).max(ZERO);
            out.add(new CreditCardSummary(a.id(),a.name(),a.institutionName(),a.currency(),a.status(),raw,raw.max(ZERO),unbilled,
                    statementMap.getOrDefault(a.id(),List.of()),dueSoon));}
        return out;
    }

    @Transactional(readOnly=true)
    public Upcoming upcoming(UUID householdId){LocalDate today=today();List<UpcomingObligation> obligations=new ArrayList<>();
        for(var s:read.statementBalances(householdId))if(!"PAID".equals(s.status())&&s.remaining().signum()>0)obligations.add(new UpcomingObligation(
                "CREDIT_CARD_STATEMENT",s.statementId(),"Fatura de cartão",s.accountId(),s.dueDate(),s.currency(),s.remaining(),s.status(),null,"COMMITMENT",
                s.dueDate().isBefore(today)?"OVERDUE":"COMMITMENT"));
        for(var t:read.pendingTransactions(householdId))obligations.add(new UpcomingObligation("PENDING_TRANSACTION",t.id(),t.description(),t.accountId(),t.date(),t.currency(),t.amount(),t.status(),t.type(),"PENDING",
                t.date().isBefore(today)?"OVERDUE":"UPCOMING"));
        obligations.sort(Comparator.comparing(UpcomingObligation::dueDate).thenComparing(UpcomingObligation::kind).thenComparing(UpcomingObligation::id));
        return new Upcoming(today,obligations);
    }

    private Period period(LocalDate start,LocalDate end){LocalDate today=today();LocalDate actualEnd=end==null?today:end;LocalDate actualStart=start==null?(end==null?today.withDayOfMonth(1):actualEnd.withDayOfMonth(1)):start;
        if(actualStart.isAfter(actualEnd))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"startDate must be on or before endDate");return new Period(actualStart,actualEnd);}
    private LocalDate today(){return businessDate(Instant.now());}
    static LocalDate businessDate(Instant instant){return instant.atZone(BUSINESS_ZONE).toLocalDate();}
    private record Period(LocalDate start,LocalDate end){}

    public enum CashFlowGrouping { DAILY,WEEKLY,MONTHLY }
    public record Summary(LocalDate startDate,LocalDate endDate,LocalDate comparisonStartDate,LocalDate comparisonEndDate,List<CurrencySummary> byCurrency,long activeFinancialAccounts,List<PeriodComparison> previousPeriodComparison){}
    public record CurrencySummary(String currency,BigDecimal accountBalance,BigDecimal cardDebt,BigDecimal financialPosition,BigDecimal realizedIncome,BigDecimal realizedExpenses,BigDecimal netResult){}
    public record PeriodComparison(String currency,BigDecimal currentNetResult,BigDecimal previousNetResult,BigDecimal change,BigDecimal changePercent){}
    public record AccountSummary(UUID id,String name,String type,String institutionName,String currency,BigDecimal openingBalance,BigDecimal calculatedBalance,String status,LocalDate lastTransactionDate){}
    public record CashFlow(LocalDate startDate,LocalDate endDate,CashFlowGrouping grouping,List<CashFlowInterval> intervals){}
    public record CashFlowInterval(LocalDate startDate,String currency,BigDecimal realizedIncome,BigDecimal realizedExpenses,BigDecimal netResult){}
    public record MonthlyEvolution(LocalDate month,String currency,BigDecimal realizedIncome,BigDecimal realizedExpenses,BigDecimal netResult,BigDecimal changePercentFromPreviousMonth){}
    public record ExpenseCategory(UUID categoryId,String category,String currency,BigDecimal total,long transactionCount,BigDecimal percentOfTotal){}
    public record RecentTransaction(UUID id,String description,String merchant,String category,UUID categoryId,UUID accountId,String accountName,BigDecimal amount,String currency,LocalDate date,String type,String status){}
    public record PageResult<T>(List<T> items,int page,int size,long totalElements,int totalPages){}
    public record StatementSummary(UUID id,LocalDate periodStart,LocalDate periodEnd,LocalDate closingDate,LocalDate dueDate,String currency,BigDecimal statementBalance,BigDecimal paidAmount,BigDecimal remaining,String status){}
    public record CreditCardSummary(UUID accountId,String name,String institutionName,String currency,String accountStatus,BigDecimal signedCalculatedBalance,BigDecimal currentDebt,BigDecimal unbilledBalanceEstimate,List<StatementSummary> closedStatements,BigDecimal upcomingStatementsRemaining){}
    public record Upcoming(LocalDate asOfDate,List<UpcomingObligation> obligations){}
    public record UpcomingObligation(String kind,UUID id,String description,UUID accountId,LocalDate dueDate,String currency,BigDecimal amount,String status,String transactionType,String valueClass,String state){}
}
