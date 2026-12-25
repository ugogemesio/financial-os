package com.financialos.finance;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/households/{householdId}/dashboard")
public class DashboardController {
    private final FinancialCoreAccess access;
    private final DashboardService dashboard;
    public DashboardController(FinancialCoreAccess access,DashboardService dashboard){this.access=access;this.dashboard=dashboard;}

    @GetMapping("/summary")
    public DashboardService.Summary summary(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails principal,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate endDate){
        access.requireMember(householdId,principal.getUsername(),false);return dashboard.summary(householdId,startDate,endDate);
    }
    @GetMapping("/accounts")
    public List<DashboardService.AccountSummary> accounts(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails principal){
        access.requireMember(householdId,principal.getUsername(),false);return dashboard.accounts(householdId);
    }
    @GetMapping("/cash-flow")
    public DashboardService.CashFlow cashFlow(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails principal,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue="MONTHLY") DashboardService.CashFlowGrouping grouping){
        access.requireMember(householdId,principal.getUsername(),false);return dashboard.cashFlow(householdId,startDate,endDate,grouping);
    }
    @GetMapping("/monthly-evolution")
    public List<DashboardService.MonthlyEvolution> monthlyEvolution(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails principal){
        access.requireMember(householdId,principal.getUsername(),false);return dashboard.monthlyEvolution(householdId);
    }
    @GetMapping("/expenses-by-category")
    public List<DashboardService.ExpenseCategory> expensesByCategory(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails principal,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate endDate){
        access.requireMember(householdId,principal.getUsername(),false);return dashboard.expensesByCategory(householdId,startDate,endDate);
    }
    @GetMapping("/recent-transactions")
    public DashboardService.PageResult<DashboardService.RecentTransaction> recent(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails principal,
            @RequestParam(required=false) UUID accountId,@RequestParam(required=false) UUID categoryId,
            @RequestParam(required=false) TransactionType type,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required=false) @DateTimeFormat(iso=DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
            @RequestParam(defaultValue="date") String sort,@RequestParam(defaultValue="desc") String direction){
        access.requireMember(householdId,principal.getUsername(),false);return dashboard.recent(householdId,accountId,categoryId,type,startDate,endDate,page,size,sort,direction);
    }
    @GetMapping("/credit-cards")
    public List<DashboardService.CreditCardSummary> creditCards(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails principal){
        access.requireMember(householdId,principal.getUsername(),false);return dashboard.creditCards(householdId);
    }
    @GetMapping("/upcoming")
    public DashboardService.Upcoming upcoming(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails principal){
        access.requireMember(householdId,principal.getUsername(),false);return dashboard.upcoming(householdId);
    }
}
