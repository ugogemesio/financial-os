package com.financialos.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DashboardReadRepository {
    private static final String EFFECT_CTE = """
        WITH RECURSIVE financial_effect(id, household_id, transaction_date, currency, category_id, income_effect, expense_effect) AS (
            SELECT t.id, t.household_id, t.transaction_date, t.currency,
                   CASE WHEN t.transaction_type='REFUND' THEN COALESCE(t.category_id, original.category_id) ELSE t.category_id END,
                   CASE WHEN t.transaction_type='INCOME' THEN t.amount ELSE 0::numeric END,
                   CASE WHEN t.transaction_type IN ('EXPENSE','CARD_PURCHASE','FEE','CASH_WITHDRAWAL') THEN t.amount
                        WHEN t.transaction_type='REFUND' THEN -t.amount ELSE 0::numeric END
            FROM financial_transaction t
            LEFT JOIN financial_transaction original ON original.household_id=t.household_id AND original.id=t.reversal_of_transaction_id
            WHERE t.household_id=:householdId AND t.status='POSTED' AND t.transaction_type<>'REVERSAL'
            UNION ALL
            SELECT reversal.id, reversal.household_id, reversal.transaction_date, reversal.currency,
                   COALESCE(reversal.category_id, target.category_id), -target.income_effect, -target.expense_effect
            FROM financial_transaction reversal
            JOIN financial_effect target ON target.household_id=reversal.household_id AND target.id=reversal.reversal_of_transaction_id
            WHERE reversal.household_id=:householdId AND reversal.status='POSTED' AND reversal.transaction_type='REVERSAL'
        )
        """;
    private final NamedParameterJdbcTemplate jdbc;
    public DashboardReadRepository(NamedParameterJdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<AccountBalance> accountBalances(UUID householdId) {
        return jdbc.query("""
            SELECT a.id, a.custom_name, a.account_type, a.institution_name, a.currency, a.opening_balance, a.status,
                   a.opening_balance + COALESCE(SUM(CASE WHEN t.id IS NOT NULL THEN p.balance_delta ELSE 0::numeric END),0::numeric) AS calculated_balance,
                   MAX(t.transaction_date) AS last_transaction_date
            FROM financial_account a
            LEFT JOIN transaction_posting p ON p.household_id=a.household_id AND p.account_id=a.id
            LEFT JOIN financial_transaction t ON t.household_id=p.household_id AND t.id=p.transaction_id AND t.status='POSTED'
            WHERE a.household_id=:householdId
            GROUP BY a.id, a.custom_name, a.account_type, a.institution_name, a.currency, a.opening_balance, a.status
            ORDER BY a.custom_name, a.id
            """, Map.of("householdId", householdId), (rs, row) -> new AccountBalance(rs.getObject("id", UUID.class),
                rs.getString("custom_name"), rs.getString("account_type"), rs.getString("institution_name"),
                rs.getString("currency"), rs.getBigDecimal("opening_balance"), rs.getBigDecimal("calculated_balance"),
                rs.getString("status"), rs.getObject("last_transaction_date", LocalDate.class)));
    }

    public Map<String, MovementTotals> movementTotals(UUID householdId, LocalDate start, LocalDate end) {
        String sql = EFFECT_CTE + """
            SELECT currency, COALESCE(SUM(income_effect),0::numeric) AS income,
                   COALESCE(SUM(expense_effect),0::numeric) AS expenses
            FROM financial_effect
            WHERE household_id=:householdId AND transaction_date BETWEEN :startDate AND :endDate
            GROUP BY currency ORDER BY currency
            """;
        return currencyTotals(sql, householdId, start, end);
    }

    public List<PeriodTotals> monthlyTotals(UUID householdId, LocalDate start, LocalDate end) {
        String sql = EFFECT_CTE + """
            SELECT date_trunc('month', transaction_date::timestamp)::date AS period_start, currency,
                   COALESCE(SUM(income_effect),0::numeric) AS income,
                   COALESCE(SUM(expense_effect),0::numeric) AS expenses
            FROM financial_effect
            WHERE household_id=:householdId AND transaction_date BETWEEN :startDate AND :endDate
            GROUP BY period_start,currency ORDER BY period_start,currency
            """;
        return jdbc.query(sql, params(householdId,start,end), (rs,row)->new PeriodTotals(
                rs.getObject("period_start",LocalDate.class),rs.getString("currency"),rs.getBigDecimal("income"),rs.getBigDecimal("expenses")));
    }

    public List<CashFlowBucket> cashFlow(UUID householdId, LocalDate start, LocalDate end, String group) {
        String unit = switch(group) { case "DAILY" -> "day"; case "WEEKLY" -> "week"; case "MONTHLY" -> "month"; default -> throw new IllegalArgumentException("Unsupported cash flow grouping"); };
        String sql = EFFECT_CTE + """
            SELECT date_trunc('%s', transaction_date::timestamp)::date AS period_start,currency,
                   COALESCE(SUM(income_effect),0::numeric) AS income,
                   COALESCE(SUM(expense_effect),0::numeric) AS expenses
            FROM financial_effect
            WHERE household_id=:householdId AND transaction_date BETWEEN :startDate AND :endDate
              AND (income_effect <> 0 OR expense_effect <> 0)
            GROUP BY period_start,currency ORDER BY period_start,currency
            """.formatted(unit);
        return jdbc.query(sql,params(householdId,start,end),(rs,row)->new CashFlowBucket(
                rs.getObject("period_start",LocalDate.class),rs.getString("currency"),rs.getBigDecimal("income"),rs.getBigDecimal("expenses")));
    }

    public List<CategoryExpense> expensesByCategory(UUID householdId, LocalDate start, LocalDate end) {
        String sql = EFFECT_CTE + """
            SELECT f.category_id,COALESCE(c.name,'Sem categoria') AS category_name,
                   f.currency,SUM(f.expense_effect) AS amount,COUNT(*) AS transaction_count
            FROM financial_effect f
            LEFT JOIN transaction_category c ON c.household_id=f.household_id AND c.id=f.category_id
            WHERE f.household_id=:householdId AND f.transaction_date BETWEEN :startDate AND :endDate
              AND f.expense_effect <> 0
            GROUP BY f.category_id,c.name,f.currency
            ORDER BY f.currency,amount DESC,category_name
            """;
        return jdbc.query(sql,params(householdId,start,end),(rs,row)->new CategoryExpense(
                rs.getObject("category_id",UUID.class),rs.getString("category_name"),rs.getString("currency"),
                rs.getBigDecimal("amount"),rs.getLong("transaction_count")));
    }

    public List<StatementBalance> statementBalances(UUID householdId) {
        return jdbc.query("""
            SELECT s.id AS statement_id,s.account_id,s.period_start,s.period_end,s.closing_date,s.due_date,s.statement_balance,
                   s.currency,s.status,COALESCE(SUM(p.amount),0::numeric) AS paid_amount
            FROM credit_card_statement s
            LEFT JOIN credit_card_statement_payment p ON p.household_id=s.household_id AND p.statement_id=s.id
            WHERE s.household_id=:householdId
            GROUP BY s.id,s.account_id,s.period_start,s.period_end,s.closing_date,s.due_date,s.statement_balance,s.currency,s.status
            ORDER BY s.closing_date DESC,s.id
            """,Map.of("householdId",householdId),(rs,row)->new StatementBalance(
                rs.getObject("statement_id",UUID.class),rs.getObject("account_id",UUID.class),
                rs.getObject("period_start",LocalDate.class),rs.getObject("period_end",LocalDate.class),
                rs.getObject("closing_date",LocalDate.class),rs.getObject("due_date",LocalDate.class),
                rs.getBigDecimal("statement_balance"),rs.getBigDecimal("paid_amount"),rs.getString("currency"),rs.getString("status")));
    }

    public List<UpcomingPending> pendingTransactions(UUID householdId) {
        return jdbc.query("""
            SELECT t.id,t.account_id,a.custom_name AS account_name,t.transaction_date,t.description_original,t.transaction_type,
                   t.status,t.amount,t.currency
            FROM financial_transaction t JOIN financial_account a ON a.household_id=t.household_id AND a.id=t.account_id
            WHERE t.household_id=:householdId AND t.status='PENDING'
            ORDER BY t.transaction_date,t.created_at,t.id
            """,Map.of("householdId",householdId),(rs,row)->new UpcomingPending(
                rs.getObject("id",UUID.class),rs.getObject("account_id",UUID.class),rs.getString("account_name"),
                rs.getObject("transaction_date",LocalDate.class),rs.getString("description_original"),rs.getString("transaction_type"),
                rs.getString("status"),rs.getBigDecimal("amount"),rs.getString("currency")));
    }

    public List<RecentTransaction> recentTransactions(UUID householdId, UUID accountId, UUID categoryId,
            String type, LocalDate start, LocalDate end, int page, int size, String sort, String direction) {
        StringBuilder where = new StringBuilder(" WHERE t.household_id=:householdId ");
        MapSqlParameterSource p = new MapSqlParameterSource("householdId",householdId);
        if(accountId!=null){where.append(" AND t.account_id=:accountId");p.addValue("accountId",accountId);}
        if(categoryId!=null){where.append(" AND t.category_id=:categoryId");p.addValue("categoryId",categoryId);}
        if(type!=null){where.append(" AND t.transaction_type=:type");p.addValue("type",type);}
        if(start!=null){where.append(" AND t.transaction_date>=:startDate");p.addValue("startDate",start);}
        if(end!=null){where.append(" AND t.transaction_date<=:endDate");p.addValue("endDate",end);}
        String order = switch(sort){case "amount" -> "t.amount"; case "date" -> "t.transaction_date"; default -> "t.transaction_date";};
        String dir = "ASC".equalsIgnoreCase(direction)?"ASC":"DESC";
        String base = " FROM financial_transaction t JOIN financial_account a ON a.household_id=t.household_id AND a.id=t.account_id " +
                "LEFT JOIN merchant m ON m.household_id=t.household_id AND m.id=t.merchant_id " +
                "LEFT JOIN transaction_category c ON c.household_id=t.household_id AND c.id=t.category_id ";
        p.addValue("limit",size).addValue("offset",(long)page*size);
        List<RecentTransaction> rows=jdbc.query("""
            SELECT t.id,t.description_original,m.name AS merchant_name,c.name AS category_name,t.category_id,t.account_id,
                   a.custom_name AS account_name,t.amount,t.currency,t.transaction_date,t.transaction_type,t.status
            """+base+where+" ORDER BY "+order+" "+dir+",t.created_at DESC,t.id ASC LIMIT :limit OFFSET :offset",p,(rs,row)->new RecentTransaction(
                rs.getObject("id",UUID.class),rs.getString("description_original"),rs.getString("merchant_name"),rs.getString("category_name"),
                rs.getObject("category_id",UUID.class),rs.getObject("account_id",UUID.class),rs.getString("account_name"),rs.getBigDecimal("amount"),
                rs.getString("currency"),rs.getObject("transaction_date",LocalDate.class),rs.getString("transaction_type"),rs.getString("status")));
        return rows;
    }
    public long countRecent(UUID householdId, UUID accountId, UUID categoryId, String type, LocalDate start, LocalDate end) {
        StringBuilder sql=new StringBuilder("SELECT COUNT(*) FROM financial_transaction t WHERE t.household_id=:householdId");
        MapSqlParameterSource p=new MapSqlParameterSource("householdId",householdId);
        if(accountId!=null){sql.append(" AND t.account_id=:accountId");p.addValue("accountId",accountId);}
        if(categoryId!=null){sql.append(" AND t.category_id=:categoryId");p.addValue("categoryId",categoryId);}
        if(type!=null){sql.append(" AND t.transaction_type=:type");p.addValue("type",type);}
        if(start!=null){sql.append(" AND t.transaction_date>=:startDate");p.addValue("startDate",start);}
        if(end!=null){sql.append(" AND t.transaction_date<=:endDate");p.addValue("endDate",end);}
        return jdbc.queryForObject(sql.toString(),p,Long.class);
    }

    private Map<String,MovementTotals> currencyTotals(String sql,UUID h,LocalDate start,LocalDate end) {
        Map<String,MovementTotals> out=new LinkedHashMap<>();
        for(MovementTotals row:jdbc.query(sql,params(h,start,end),(rs,i)->new MovementTotals(rs.getString("currency"),rs.getBigDecimal("income"),rs.getBigDecimal("expenses"))))out.put(row.currency(),row);
        return out;
    }
    private MapSqlParameterSource params(UUID h,LocalDate start,LocalDate end){return new MapSqlParameterSource().addValue("householdId",h).addValue("startDate",start).addValue("endDate",end);}
    public record AccountBalance(UUID id,String name,String type,String institutionName,String currency,BigDecimal openingBalance,BigDecimal calculatedBalance,String status,LocalDate lastTransactionDate){}
    public record MovementTotals(String currency,BigDecimal income,BigDecimal expenses){public BigDecimal net(){return income.subtract(expenses);}}
    public record PeriodTotals(LocalDate periodStart,String currency,BigDecimal income,BigDecimal expenses){}
    public record CashFlowBucket(LocalDate periodStart,String currency,BigDecimal income,BigDecimal expenses){public BigDecimal net(){return income.subtract(expenses);}}
    public record CategoryExpense(UUID categoryId,String categoryName,String currency,BigDecimal amount,long transactionCount){}
    public record StatementBalance(UUID statementId,UUID accountId,LocalDate periodStart,LocalDate periodEnd,LocalDate closingDate,LocalDate dueDate,BigDecimal statementBalance,BigDecimal paidAmount,String currency,String status){public BigDecimal remaining(){return statementBalance.subtract(paidAmount).max(BigDecimal.ZERO);}}
    public record UpcomingPending(UUID id,UUID accountId,String accountName,LocalDate date,String description,String type,String status,BigDecimal amount,String currency){}
    public record RecentTransaction(UUID id,String description,String merchant,String category,UUID categoryId,UUID accountId,String accountName,BigDecimal amount,String currency,LocalDate date,String type,String status){}
}
