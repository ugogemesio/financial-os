package com.financialos;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.financialos.finance.*;
import com.financialos.household.HouseholdRepository;
import com.financialos.household.HouseholdMemberRepository;
import com.financialos.identity.UserRepository;
import com.financialos.importing.*;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class DashboardIntegrationTest {
 @Autowired MockMvc mvc; @Autowired UserRepository users; @Autowired HouseholdRepository households;
 @Autowired HouseholdMemberRepository members; @Autowired FinancialAccountRepository accounts;
 @Autowired FinancialTransactionRepository transactions; @Autowired TransactionPostingRepository postings;
 @Autowired TransactionChangeAuditRepository audits; @Autowired ImportRecordRepository records; @Autowired ImportBatchRepository batches;
 @Autowired ImportProfileRepository profiles; @Autowired JdbcTemplate jdbc;
 @BeforeEach void clear(){
  jdbc.update("delete from financial_transfer_match");jdbc.update("delete from financial_reconciliation_item");
  jdbc.update("delete from credit_card_statement_payment");jdbc.update("delete from credit_card_statement_purchase");
  jdbc.update("delete from credit_card_statement");jdbc.update("delete from financial_snapshot");records.deleteAll();batches.deleteAll();profiles.deleteAll();
  audits.deleteAll();postings.deleteAll();transactions.deleteAll();jdbc.update("delete from merchant");jdbc.update("delete from transaction_category");
  accounts.deleteAll();members.deleteAll();users.deleteAll();households.deleteAll();
 }

 @Test void summaryUsesTransactionsOnceAndComparesEquivalentPreviousPeriodByCurrency() throws Exception {
  UserHousehold u=user("dash-summary@example.local");String brl=account(u,"CURRENT","1000","BRL");String eur=account(u,"SAVINGS","250","EUR");
  String grocery=category(u,"Mercado","EXPENSE");String salary=category(u,"Salário","INCOME");
  transaction(u,brl,"INCOME","1000","1000","2026-11-05",salary,null);
  String expense=transaction(u,brl,"EXPENSE","100","-100","2026-11-10",grocery,null);
  transaction(u,brl,"REFUND","20","20","2026-11-12",grocery,expense);
  transaction(u,brl,"INCOME","500","500","2026-12-05",salary,null);
  transaction(u,brl,"EXPENSE","80","-80","2026-12-10",grocery,null);
  String reversedExpense=transaction(u,brl,"EXPENSE","30","-30","2026-12-15",grocery,null);
  String expenseReversal=transaction(u,brl,"REVERSAL","30","30","2026-12-16",grocery,reversedExpense);
  transaction(u,brl,"REVERSAL","30","-30","2026-12-17",grocery,expenseReversal);
  String reversedIncome=transaction(u,brl,"INCOME","25","25","2026-12-17",salary,null);
  transaction(u,brl,"REVERSAL","25","-25","2026-12-18",null,reversedIncome);
  transaction(u,brl,"INTERNAL_TRANSFER","50","-50","2026-12-11",null,null,account(u,"PAYMENT","0","BRL"));
  LocalDate start=LocalDate.of(2026,12,1),end=LocalDate.of(2026,12,31);
  mvc.perform(get(path(u,"/dashboard/summary")).param("startDate",start.toString()).param("endDate",end.toString()).session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.byCurrency.length()").value(2))
   .andExpect(jsonPath("$.byCurrency[0].currency").value("BRL"))
   .andExpect(jsonPath("$.byCurrency[0].realizedIncome").value(500.0))
   .andExpect(jsonPath("$.byCurrency[0].realizedExpenses").value(110.0))
   .andExpect(jsonPath("$.byCurrency[0].netResult").value(390.0))
   .andExpect(jsonPath("$.byCurrency[0].accountBalance").value(2310.0))
   .andExpect(jsonPath("$.byCurrency[1].currency").value("EUR"))
   .andExpect(jsonPath("$.byCurrency[1].accountBalance").value(250.0))
   .andExpect(jsonPath("$.byCurrency[1].realizedIncome").value(0.0))
   .andExpect(jsonPath("$.previousPeriodComparison[0].previousNetResult").value(920.0))
   .andExpect(jsonPath("$.previousPeriodComparison[0].change").value(-530.0));
 }

 @Test void emptyHouseholdAndDateValidationAreHandled() throws Exception {
  UserHousehold u=user("dash-empty@example.local");
  mvc.perform(get(path(u,"/dashboard/summary")).param("startDate","2026-12-20").param("endDate","2026-12-01").session(u.session())).andExpect(status().isBadRequest());
  mvc.perform(get(path(u,"/dashboard/summary")).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$.activeFinancialAccounts").value(0)).andExpect(jsonPath("$.byCurrency.length()").value(0));
  mvc.perform(get(path(u,"/dashboard/recent-transactions")).param("size","101").session(u.session())).andExpect(status().isBadRequest());
 }

 @Test void cashFlowGroupingExcludesTransfersAndCardBillPayments() throws Exception {
  UserHousehold u=user("dash-flow@example.local");String bank=account(u,"CURRENT","1000","BRL");String card=account(u,"CREDIT_CARD","0","BRL");
  String expenseCategory=category(u,"Compras","EXPENSE");String incomeCategory=category(u,"Salário","INCOME");
  transaction(u,bank,"INCOME","300","300","2026-12-01",incomeCategory,null);
  transaction(u,bank,"EXPENSE","100","-100","2026-12-01",expenseCategory,null);
  transaction(u,card,"CARD_PURCHASE","60","60","2026-12-02",expenseCategory,null);
  transaction(u,bank,"CARD_BILL_PAYMENT","60","-60","2026-12-04",null,null,card,true);
  transaction(u,bank,"INTERNAL_TRANSFER","30","-30","2026-12-05",null,null,account(u,"SAVINGS","0","BRL"));
  mvc.perform(get(path(u,"/dashboard/cash-flow")).param("startDate","2026-12-01").param("endDate","2026-12-07").param("grouping","DAILY").session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.intervals.length()").value(2))
   .andExpect(jsonPath("$.intervals[0].startDate").value("2026-12-01"))
   .andExpect(jsonPath("$.intervals[0].realizedIncome").value(300.0))
   .andExpect(jsonPath("$.intervals[0].realizedExpenses").value(100.0))
   .andExpect(jsonPath("$.intervals[1].realizedExpenses").value(60.0));
  mvc.perform(get(path(u,"/dashboard/cash-flow")).param("startDate","2026-12-01").param("endDate","2026-12-31").param("grouping","WEEKLY").session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.grouping").value("WEEKLY"));
  mvc.perform(get(path(u,"/dashboard/cash-flow")).param("startDate","2026-12-01").param("endDate","2026-12-31").param("grouping","MONTHLY").session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.intervals.length()").value(1)).andExpect(jsonPath("$.intervals[0].netResult").value(140.0));
  mvc.perform(get(path(u,"/dashboard/recent-transactions")).param("type","INTERNAL_TRANSFER").session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
 }

 @Test void monthlyEvolutionIncludesZeroMonthsAndCategoriesDoNotMultiplyPostings() throws Exception {
  UserHousehold u=user("dash-category@example.local");String a=account(u,"CURRENT","1000","BRL");String b=account(u,"SAVINGS","0","BRL");
  String cat=category(u,"Casa","EXPENSE");LocalDate today=LocalDate.now(ZoneId.of("America/Sao_Paulo"));YearMonth current=YearMonth.from(today);LocalDate expenseDate=current.minusMonths(1).atDay(5);
  transaction(u,a,"EXPENSE","40","-40",expenseDate.toString(),cat,null);
  mvc.perform(get(path(u,"/dashboard/expenses-by-category")).param("startDate",current.minusMonths(1).atDay(1).toString()).param("endDate",current.minusMonths(1).atEndOfMonth().toString()).session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].category").value("Casa"))
   .andExpect(jsonPath("$[0].total").value(40.0)).andExpect(jsonPath("$[0].transactionCount").value(1)).andExpect(jsonPath("$[0].percentOfTotal").value(100.0));
  transaction(u,a,"EXPENSE","15","-15",expenseDate.plusDays(1).toString(),null,null);
  mvc.perform(get(path(u,"/dashboard/expenses-by-category")).param("startDate",current.minusMonths(1).atDay(1).toString()).param("endDate",current.minusMonths(1).atEndOfMonth().toString()).session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[?(@.category == 'Sem categoria')].total").value(org.hamcrest.Matchers.contains(15.0)))
   .andExpect(jsonPath("$[?(@.category == 'Casa')].percentOfTotal").value(org.hamcrest.Matchers.contains(72.73)));
  mvc.perform(get(path(u,"/dashboard/monthly-evolution")).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(12)).andExpect(jsonPath("$[11].month").value(current.atDay(1).toString())).andExpect(jsonPath("$[11].realizedExpenses").value(0.0)).andExpect(jsonPath("$[11].changePercentFromPreviousMonth").value(100.0));
 }

 @Test void recentTransactionsFiltersAndPaginatesAndHouseholdIsolated() throws Exception {
  UserHousehold u=user("dash-recent@example.local"),other=user("dash-foreign@example.local");String a=account(u,"CURRENT","0","BRL"),foreign=account(other,"CURRENT","0","BRL");String c=category(u,"Food","EXPENSE");
  transaction(u,a,"EXPENSE","10","-10","2026-12-01",c,null);transaction(u,a,"EXPENSE","20","-20","2026-12-02",c,null);transaction(other,foreign,"EXPENSE","99","-99","2026-12-03",null,null);
  mvc.perform(get(path(u,"/dashboard/recent-transactions")).param("categoryId",c).param("startDate","2026-12-01").param("endDate","2026-12-02").param("page","0").param("size","1").session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].amount").value(20.0));
  mvc.perform(get("/api/households/"+UUID.randomUUID()+"/dashboard/accounts").session(u.session())).andExpect(status().isNotFound());
  mvc.perform(get(path(other,"/dashboard/summary")).session(other.session())).andExpect(status().isOk()).andExpect(jsonPath("$.byCurrency[0].accountBalance").value(-99.0)).andExpect(jsonPath("$.byCurrency[0].realizedExpenses").value(99.0));
  mvc.perform(get(path(u,"/dashboard/summary")).session(other.session())).andExpect(status().isNotFound());
 }

 @Test void cardDashboardSeparatesDebtFromPaidAndUpcomingAmounts() throws Exception {
  UserHousehold u=user("dash-cards@example.local");String bank=account(u,"CURRENT","500","BRL"),card=account(u,"CREDIT_CARD","0","BRL");String category=category(u,"Travel","EXPENSE");
  LocalDate today=LocalDate.now(ZoneId.of("America/Sao_Paulo"));LocalDate close=today.minusDays(2),due=today.plusDays(4);
  String purchase=transaction(u,card,"CARD_PURCHASE","100","100",today.minusDays(5).toString(),category,null);
  MvcResult stmt=mvc.perform(post(path(u,"/card-statements")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
    .content("{\"accountId\":\""+card+"\",\"periodStart\":\""+today.minusDays(20)+"\",\"periodEnd\":\""+close+"\",\"closingDate\":\""+close+"\",\"dueDate\":\""+due+"\",\"balance\":100}")).andExpect(status().isOk()).andReturn();
  String statement=json(stmt,"$.id");mvc.perform(post(path(u,"/card-statements/"+statement+"/purchases/"+purchase)).session(u.session()).with(csrf())).andExpect(status().isOk());
  mvc.perform(post(path(u,"/card-statements/"+statement+"/payments")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"bankAccountId\":\""+bank+"\",\"date\":\""+today+"\",\"amount\":40}")).andExpect(status().isOk());
  pendingExpense(u,bank,today,"Scheduled debit",25);
  mvc.perform(get(path(u,"/dashboard/credit-cards")).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$[0].currentDebt").value(60.0))
   .andExpect(jsonPath("$[0].closedStatements[0].paidAmount").value(40.0)).andExpect(jsonPath("$[0].closedStatements[0].remaining").value(60.0));
  mvc.perform(get(path(u,"/dashboard/upcoming")).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$.obligations.length()").value(2))
   .andExpect(jsonPath("$.obligations[0].kind").value("PENDING_TRANSACTION")).andExpect(jsonPath("$.obligations[0].valueClass").value("PENDING"))
   .andExpect(jsonPath("$.obligations[0].state").value("UPCOMING"))
   .andExpect(jsonPath("$.obligations[1].kind").value("CREDIT_CARD_STATEMENT")).andExpect(jsonPath("$.obligations[1].amount").value(60.0))
   .andExpect(jsonPath("$.obligations[1].state").value("COMMITMENT"));
  mvc.perform(get(path(u,"/dashboard/summary")).param("startDate",today.minusDays(5).toString()).param("endDate",today.toString()).session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.byCurrency[0].realizedExpenses").value(100.0)).andExpect(jsonPath("$.byCurrency[0].cardDebt").value(60.0));
 }

 @Test void upcomingKeepsOverdueAndFuturePendingBeyondTwoHundredWithoutLeakingHouseholds() throws Exception {
  UserHousehold u=user("dash-upcoming-limit@example.local"),other=user("dash-upcoming-foreign@example.local");
  String a=account(u,"CURRENT","0","BRL"),foreign=account(other,"CURRENT","0","BRL");LocalDate today=LocalDate.now(ZoneId.of("America/Sao_Paulo"));
  pendingExpense(u,a,today.minusDays(1),"Overdue",11);
  for(int i=0;i<204;i++)pendingExpense(u,a,today.plusDays(1+(i%4)),"Pending "+i,10+i);
  pendingExpense(u,a,today,"Today",19);pendingExpense(other,foreign,today.plusDays(1),"Foreign",999);
  MvcResult result=mvc.perform(get(path(u,"/dashboard/upcoming")).session(u.session())).andExpect(status().isOk()).andReturn();
  java.util.List<java.util.Map<String,Object>> obligations=com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(),"$.obligations");
  org.junit.jupiter.api.Assertions.assertEquals(206,obligations.size());
  org.junit.jupiter.api.Assertions.assertEquals("OVERDUE",obligations.get(0).get("state"));
  org.junit.jupiter.api.Assertions.assertEquals(today.minusDays(1).toString(),obligations.get(0).get("dueDate"));
  org.junit.jupiter.api.Assertions.assertEquals("UPCOMING",obligations.get(1).get("state"));
  org.junit.jupiter.api.Assertions.assertTrue(obligations.stream().noneMatch(o->"Foreign".equals(o.get("description"))));
  org.junit.jupiter.api.Assertions.assertTrue(obligations.stream().anyMatch(o->"Today".equals(o.get("description"))&&"UPCOMING".equals(o.get("state"))));
 }

 @Test void upcomingIncludesUnpaidAndPartiallyPaidOverdueStatementsButNotPaidOrForeignStatements() throws Exception {
  UserHousehold u=user("dash-statement-due@example.local"),other=user("dash-statement-foreign@example.local");
  String bank=account(u,"CURRENT","500","BRL"),card=account(u,"CREDIT_CARD","0","BRL"),foreignCard=account(other,"CREDIT_CARD","0","BRL");
  LocalDate today=LocalDate.now(ZoneId.of("America/Sao_Paulo"));
  String overdue=statement(u,card,today.minusDays(4),100),partial=statement(u,card,today.minusDays(3),100);
  String paid=statement(u,card,today.minusDays(2),100),dueToday=statement(u,card,today,50),future=statement(u,card,today.plusDays(5),60);
  String foreign=statement(other,foreignCard,today.plusDays(2),700);
  payStatement(u,partial,bank,today,30);payStatement(u,paid,bank,today,100);

  MvcResult result=mvc.perform(get(path(u,"/dashboard/upcoming")).session(u.session())).andExpect(status().isOk()).andReturn();
  java.util.List<java.util.Map<String,Object>> obligations=com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(),"$.obligations");
  org.junit.jupiter.api.Assertions.assertEquals(4,obligations.size());
  org.junit.jupiter.api.Assertions.assertEquals(4,obligations.stream().map(o->o.get("id")).distinct().count());
  org.junit.jupiter.api.Assertions.assertTrue(obligations.stream().noneMatch(o->paid.equals(o.get("id"))||foreign.equals(o.get("id"))));
  assertStatementObligation(obligations,overdue,"OVERDUE",100.0);
  assertStatementObligation(obligations,partial,"OVERDUE",70.0);
  assertStatementObligation(obligations,dueToday,"COMMITMENT",50.0);
  assertStatementObligation(obligations,future,"COMMITMENT",60.0);
 }

 @Test void recentTransactionsUseIdAsStableTieBreakerAcrossPages() throws Exception {
  UserHousehold u=user("dash-recent-tie@example.local"),other=user("dash-recent-tie-foreign@example.local");
  String a=account(u,"CURRENT","0","BRL"),foreign=account(other,"CURRENT","0","BRL");String date="2026-12-20";
  java.util.List<String> ids=new java.util.ArrayList<>();
  for(int i=0;i<4;i++)ids.add(transaction(u,a,"EXPENSE","25","-25",date,null,null));
  transaction(other,foreign,"EXPENSE","25","-25",date,null,null);
  jdbc.update("UPDATE financial_transaction SET created_at=? WHERE id IN (?,?,?,?)",java.sql.Timestamp.from(java.time.Instant.parse("2026-01-01T00:00:00Z")),
   UUID.fromString(ids.get(0)),UUID.fromString(ids.get(1)),UUID.fromString(ids.get(2)),UUID.fromString(ids.get(3)));
  java.util.List<String> expected=ids.stream().sorted().toList();
  java.util.List<String> page0=recentIds(u,0),page1=recentIds(u,1),page0Again=recentIds(u,0),page1Again=recentIds(u,1);
  org.junit.jupiter.api.Assertions.assertEquals(expected.subList(0,2),page0);
  org.junit.jupiter.api.Assertions.assertEquals(expected.subList(2,4),page1);
  org.junit.jupiter.api.Assertions.assertEquals(page0,page0Again);
  org.junit.jupiter.api.Assertions.assertEquals(page1,page1Again);
  org.junit.jupiter.api.Assertions.assertTrue(java.util.Collections.disjoint(page0,page1));
 }

 private void assertStatementObligation(java.util.List<java.util.Map<String,Object>> obligations,String id,String state,double amount){
  java.util.List<java.util.Map<String,Object>> matching=obligations.stream().filter(o->id.equals(o.get("id"))).toList();
  org.junit.jupiter.api.Assertions.assertEquals(1,matching.size());
  org.junit.jupiter.api.Assertions.assertEquals("CREDIT_CARD_STATEMENT",matching.get(0).get("kind"));
  org.junit.jupiter.api.Assertions.assertEquals("COMMITMENT",matching.get(0).get("valueClass"));
  org.junit.jupiter.api.Assertions.assertEquals(state,matching.get(0).get("state"));
  org.junit.jupiter.api.Assertions.assertEquals(amount,((Number)matching.get(0).get("amount")).doubleValue());
 }

 private java.util.List<String> recentIds(UserHousehold u,int page)throws Exception{
  MvcResult result=mvc.perform(get(path(u,"/dashboard/recent-transactions")).param("type","EXPENSE").param("startDate","2026-12-20").param("endDate","2026-12-20")
    .param("sort","amount").param("direction","asc").param("page",Integer.toString(page)).param("size","2").session(u.session()))
    .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(4)).andReturn();
  return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(),"$.items[*].id");
 }

 private String statement(UserHousehold u,String card,LocalDate due,int balance)throws Exception{
  LocalDate closing=due.minusDays(1);
  MvcResult result=mvc.perform(post(path(u,"/card-statements")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
    .content("{\"accountId\":\""+card+"\",\"periodStart\":\""+closing.minusDays(29)+"\",\"periodEnd\":\""+closing+"\",\"closingDate\":\""+closing+"\",\"dueDate\":\""+due+"\",\"balance\":"+balance+"}"))
    .andExpect(status().isOk()).andReturn();
  return json(result,"$.id");
 }

 private void payStatement(UserHousehold u,String statement,String bank,LocalDate date,int amount)throws Exception{
  mvc.perform(post(path(u,"/card-statements/"+statement+"/payments")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
    .content("{\"bankAccountId\":\""+bank+"\",\"date\":\""+date+"\",\"amount\":"+amount+"}"))
    .andExpect(status().isOk());
 }

 @Test void recentTransactionsFilterSortAndPaginateStablyAcrossMonthAndYearBoundaries() throws Exception {
  UserHousehold u=user("dash-recent-sort@example.local"),other=user("dash-recent-sort-foreign@example.local");
  String a=account(u,"CURRENT","0","BRL"),b=account(u,"SAVINGS","0","BRL"),foreign=account(other,"CURRENT","0","BRL");
  String cat=category(u,"Boundary","EXPENSE");
  transaction(u,a,"EXPENSE","30","-30","2026-12-31",cat,null);
  transaction(u,a,"EXPENSE","10","-10","2027-01-01",cat,null);
  transaction(u,b,"INCOME","20","20","2027-01-01",null,null);
  transaction(other,foreign,"EXPENSE","999","-999","2027-01-01",null,null);
  mvc.perform(get(path(u,"/dashboard/recent-transactions")).param("accountId",a).param("type","EXPENSE").param("startDate","2026-12-31").param("endDate","2027-01-01").param("sort","amount").param("direction","asc").session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(2)).andExpect(jsonPath("$.items[0].amount").value(10.0)).andExpect(jsonPath("$.items[1].amount").value(30.0));
  mvc.perform(get(path(u,"/dashboard/recent-transactions")).param("accountId",a).param("type","EXPENSE").param("startDate","2026-12-31").param("endDate","2027-01-01").param("sort","amount").param("direction","desc").param("page","0").param("size","1").session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].amount").value(30.0));
  String first=json(mvc.perform(get(path(u,"/dashboard/recent-transactions")).param("accountId",a).param("type","EXPENSE").param("sort","amount").param("direction","desc").param("page","0").param("size","1").session(u.session())).andExpect(status().isOk()).andReturn(),"$.items[0].id");
  String repeat=json(mvc.perform(get(path(u,"/dashboard/recent-transactions")).param("accountId",a).param("type","EXPENSE").param("sort","amount").param("direction","desc").param("page","0").param("size","1").session(u.session())).andExpect(status().isOk()).andReturn(),"$.items[0].id");
  org.junit.jupiter.api.Assertions.assertEquals(first,repeat);
  mvc.perform(get(path(u,"/dashboard/recent-transactions")).param("accountId",b).param("type","INCOME").session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.items[0].amount").value(20.0));
  mvc.perform(get(path(u,"/dashboard/recent-transactions")).param("accountId",foreign).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
 }

 @Test void refundsAndReversalsOffsetExpenseOnceAndClosedCardsWithDebtRemainVisible() throws Exception {
  UserHousehold u=user("dash-refund-closed@example.local"),other=user("dash-refund-closed-foreign@example.local");
  String bank=account(u,"CURRENT","0","BRL"),card=account(u,"CREDIT_CARD","0","BRL"),foreignCard=account(other,"CREDIT_CARD","0","BRL");
  String cat=category(u,"Expense","EXPENSE"),foreignCat=category(other,"Expense","EXPENSE");LocalDate today=LocalDate.now(ZoneId.of("America/Sao_Paulo"));
  String refunded=transaction(u,bank,"EXPENSE","40","-40",today.toString(),cat,null);
  transaction(u,bank,"REFUND","10","10",today.toString(),cat,refunded);
  String reversed=transaction(u,bank,"EXPENSE","20","-20",today.toString(),cat,null);
  transaction(u,bank,"REVERSAL","20","20",today.toString(),cat,reversed);
  transaction(u,card,"CARD_PURCHASE","75","75",today.toString(),cat,null);
  transaction(other,foreignCard,"CARD_PURCHASE","999","999",today.toString(),foreignCat,null);
  jdbc.update("update financial_account set status='CLOSED' where id=?",UUID.fromString(card));
  mvc.perform(get(path(u,"/dashboard/summary")).param("startDate",today.toString()).param("endDate",today.toString()).session(u.session()))
   .andExpect(status().isOk()).andExpect(jsonPath("$.byCurrency[0].realizedExpenses").value(105.0)).andExpect(jsonPath("$.byCurrency[0].cardDebt").value(75.0));
  mvc.perform(get(path(u,"/dashboard/credit-cards")).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
   .andExpect(jsonPath("$[0].accountStatus").value("CLOSED")).andExpect(jsonPath("$[0].currentDebt").value(75.0));
 }

 private UserHousehold user(String email)throws Exception{mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\""+email+"\",\"password\":\"local-password-123\",\"householdName\":\"Casa\"}")).andExpect(status().isCreated());MvcResult login=mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\""+email+"\",\"password\":\"local-password-123\"}")).andExpect(status().isOk()).andReturn();MockHttpSession session=(MockHttpSession)login.getRequest().getSession(false);MvcResult hh=mvc.perform(get("/api/households").session(session)).andReturn();return new UserHousehold(com.jayway.jsonpath.JsonPath.read(hh.getResponse().getContentAsString(),"$[0].id"),session);}
 private String account(UserHousehold u,String type,String opening,String currency)throws Exception{MvcResult r=mvc.perform(post(path(u,"/accounts")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"type\":\""+type+"\",\"customName\":\""+type+"\",\"currency\":\""+currency+"\",\"openingBalance\":"+opening+"}")).andExpect(status().isOk()).andReturn();return json(r,"$.id");}
 private String category(UserHousehold u,String name,String kind)throws Exception{MvcResult r=mvc.perform(post(path(u,"/categories")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\""+name+"\",\"kind\":\""+kind+"\"}")).andExpect(status().isOk()).andReturn();return json(r,"$.id");}
 private void pendingExpense(UserHousehold u,String account,LocalDate date,String description,int amount)throws Exception{String body="{\"accountId\":\""+account+"\",\"transactionDate\":\""+date+"\",\"descriptionOriginal\":\""+description+"\",\"amount\":"+amount+",\"currency\":\"BRL\",\"type\":\"EXPENSE\",\"status\":\"PENDING\",\"source\":\"MANUAL\",\"postings\":[{\"accountId\":\""+account+"\",\"balanceDelta\":-"+amount+"}]}";mvc.perform(post(path(u,"/transactions")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());}
 private String transaction(UserHousehold u,String account,String type,String amount,String delta,String date,String category,String reversal)throws Exception{return transaction(u,account,type,amount,delta,date,category,reversal,null);}
 private String transaction(UserHousehold u,String account,String type,String amount,String delta,String date,String category,String reversal,String secondAccount)throws Exception{return transaction(u,account,type,amount,delta,date,category,reversal,secondAccount,false);}
 private String transaction(UserHousehold u,String account,String type,String amount,String delta,String date,String category,String reversal,String secondAccount,boolean sameSign)throws Exception{
  String postingsJson="{\"accountId\":\""+account+"\",\"balanceDelta\":"+delta+"}";if(secondAccount!=null){String secondDelta=sameSign?delta:(delta.startsWith("-")?delta.substring(1):"-"+delta);postingsJson+=",{\"accountId\":\""+secondAccount+"\",\"balanceDelta\":"+secondDelta+"}";}
  String body="{\"accountId\":\""+account+"\",\"transactionDate\":\""+date+"\",\"descriptionOriginal\":\"Dashboard " + type + "\",\"descriptionNormalized\":\"dashboard " + type.toLowerCase()+"\",\"amount\":"+amount+",\"currency\":\"BRL\",\"type\":\""+type+"\",\"status\":\"POSTED\",\"source\":\"MANUAL\",\"categoryId\":"+(category==null?"null":"\""+category+"\"")+",\"reversalOfTransactionId\":"+(reversal==null?"null":"\""+reversal+"\"")+",\"postings\":["+postingsJson+"]}";
  MvcResult r=mvc.perform(post(path(u,"/transactions")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn();return json(r,"$.id");
 }
 private String path(UserHousehold u,String suffix){return "/api/households/"+u.household()+suffix;}private String json(MvcResult r,String path)throws Exception{return com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(),path);}
 private record UserHousehold(String household,MockHttpSession session){}
}
