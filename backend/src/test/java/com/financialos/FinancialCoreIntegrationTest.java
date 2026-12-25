package com.financialos;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.financialos.finance.FinancialAccountRepository;
import com.financialos.finance.FinancialTransactionRepository;
import com.financialos.finance.MerchantRepository;
import com.financialos.finance.TransactionCategoryRepository;
import com.financialos.finance.TransactionChangeAuditRepository;
import com.financialos.finance.TransactionPostingRepository;
import com.financialos.household.HouseholdMemberRepository;
import com.financialos.household.HouseholdRepository;
import com.financialos.identity.UserRepository;
import com.financialos.importing.ImportBatchRepository;
import com.financialos.importing.ImportProfileRepository;
import com.financialos.importing.ImportRecordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FinancialCoreIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired HouseholdRepository households;
    @Autowired HouseholdMemberRepository members;
    @Autowired FinancialAccountRepository accounts;
    @Autowired TransactionCategoryRepository categories;
    @Autowired MerchantRepository merchants;
    @Autowired FinancialTransactionRepository transactions;
    @Autowired TransactionPostingRepository postings;
    @Autowired TransactionChangeAuditRepository audits;
    @Autowired ImportRecordRepository importRecords;
    @Autowired ImportBatchRepository importBatches;
    @Autowired ImportProfileRepository importProfiles;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clearDatabase() {
        jdbc.update("delete from financial_transfer_match"); jdbc.update("delete from financial_reconciliation_item");
        jdbc.update("delete from credit_card_statement_payment"); jdbc.update("delete from credit_card_statement_purchase");
        jdbc.update("delete from credit_card_statement"); jdbc.update("delete from financial_snapshot");
        importRecords.deleteAll();
        importBatches.deleteAll();
        importProfiles.deleteAll();
        audits.deleteAll();
        postings.deleteAll();
        transactions.deleteAll();
        merchants.deleteAll();
        categories.deleteAll();
        accounts.deleteAll();
        members.deleteAll();
        users.deleteAll();
        households.deleteAll();
    }

    @Test
    void accountAndTransactionReadsAreScopedToAuthenticatedHousehold() throws Exception {
        TestUser first = registerAndLogin("core-a@example.local", "Casa A");
        TestUser second = registerAndLogin("core-b@example.local", "Casa B");
        String accountId = createAccount(second, "Conta B", "CURRENT", "100.00");

        mvc.perform(get(path(first, "/accounts/" + accountId)).session(first.session()))
                .andExpect(status().isNotFound());
        mvc.perform(post(path(first, "/transactions")).session(first.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(income(accountId, "10.00")))
                .andExpect(status().isNotFound());
        mvc.perform(get(path(second, "/accounts")).session(second.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(accountId))
                .andExpect(jsonPath("$[0].openingBalance").value(100.0))
                .andExpect(jsonPath("$[0].calculatedBalance").value(100.0));
    }

    @Test
    void cardPurchaseCountsAsExpenseAndBillPaymentDoesNotCountAgain() throws Exception {
        TestUser user = registerAndLogin("card@example.local", "Casa Cartão");
        String bankAccount = createAccount(user, "Conta corrente", "CURRENT", "1000.00");
        String cardAccount = createAccount(user, "Cartão", "CREDIT_CARD", "0.00");
        String category = createCategory(user, "Alimentação");

        MvcResult purchase = mvc.perform(post(path(user, "/transactions")).session(user.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(cardPurchase(cardAccount, category, "50.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("CARD_PURCHASE"))
                .andExpect(jsonPath("$.postings[0].balanceDelta").value(50.0)).andReturn();
        String purchaseId = com.jayway.jsonpath.JsonPath.read(purchase.getResponse().getContentAsString(), "$.id");

        mvc.perform(post(path(user, "/transactions")).session(user.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(cardPayment(bankAccount, cardAccount, "50.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("CARD_BILL_PAYMENT"))
                .andExpect(jsonPath("$.postings.length()").value(2));

        mvc.perform(post(path(user, "/transactions")).session(user.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(refund(cardAccount, category, purchaseId, "10.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("REFUND"));

        mvc.perform(get(path(user, "/transactions/summary")).session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.netPostedExpenses").value(40.0));
        mvc.perform(get(path(user, "/accounts")).session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].customName").value("Cartão"))
                .andExpect(jsonPath("$[0].calculatedBalance").value(-10.0))
                .andExpect(jsonPath("$[1].customName").value("Conta corrente"))
                .andExpect(jsonPath("$[1].calculatedBalance").value(950.0));
    }

    @Test
    void internalTransferChangesBothBalancesButIsNotIncomeOrExpense() throws Exception {
        TestUser user = registerAndLogin("transfer@example.local", "Casa Transferência");
        String sourceAccount = createAccount(user, "Conta A", "CURRENT", "100.00");
        String destinationAccount = createAccount(user, "Conta B", "SAVINGS", "10.00");

        mvc.perform(post(path(user, "/transactions")).session(user.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(transfer(sourceAccount, destinationAccount, "25.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("INTERNAL_TRANSFER"))
                .andExpect(jsonPath("$.postings.length()").value(2));
        mvc.perform(get(path(user, "/transactions/summary")).session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.netPostedExpenses").value(0.0));
        mvc.perform(get(path(user, "/accounts")).session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].calculatedBalance").value(75.0))
                .andExpect(jsonPath("$[1].calculatedBalance").value(35.0));
    }

    @Test
    void manualCategoryChangesPreserveOriginalDescriptionAndRecordAuditValues() throws Exception {
        TestUser user = registerAndLogin("audit@example.local", "Casa Auditoria");
        String accountId = createAccount(user, "Conta", "CURRENT", "200.00");
        String firstCategory = createCategory(user, "Mercado");
        String secondCategory = createCategory(user, "Alimentação");
        MvcResult transactionResult = mvc.perform(post(path(user, "/transactions")).session(user.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(expense(accountId, firstCategory, "12.50")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.descriptionOriginal").value("COMPRA MERCADO 0042"))
                .andReturn();
        String transactionId = com.jayway.jsonpath.JsonPath.read(transactionResult.getResponse().getContentAsString(), "$.id");

        mvc.perform(patch(path(user, "/transactions/" + transactionId + "/category"))
                        .session(user.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":\"" + secondCategory + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.descriptionOriginal").value("COMPRA MERCADO 0042"))
                .andExpect(jsonPath("$.categoryId").value(secondCategory));

        mvc.perform(patch(path(user, "/transactions/" + transactionId + "/amount"))
                        .session(user.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10.00}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(10.0))
                .andExpect(jsonPath("$.originalAmount").value(12.5))
                .andExpect(jsonPath("$.descriptionOriginal").value("COMPRA MERCADO 0042"))
                .andExpect(jsonPath("$.postings[0].balanceDelta").value(-10.0));

        mvc.perform(get(path(user, "/transactions/" + transactionId + "/audit")).session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].fieldName").value("amount"))
                .andExpect(jsonPath("$[0].previousValue").value("12.5000"))
                .andExpect(jsonPath("$[0].newValue").value("10.00"))
                .andExpect(jsonPath("$[0].actorUserId").value(user.userId()))
                .andExpect(jsonPath("$[1].fieldName").value("category_id"))
                .andExpect(jsonPath("$[1].previousValue").value(firstCategory))
                .andExpect(jsonPath("$[1].newValue").value(secondCategory))
                .andExpect(jsonPath("$[0].changedAt").exists());

        mvc.perform(post(path(user, "/transactions")).session(user.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(reversal(accountId, transactionId, "10.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("REVERSAL"));
        mvc.perform(get(path(user, "/transactions/summary")).session(user.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.netPostedExpenses").value(0.0));
    }

    private TestUser registerAndLogin(String email, String householdName) throws Exception {
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"local-password-123\",\"householdName\":\"" + householdName + "\"}"))
                .andExpect(status().isCreated());
        MvcResult login = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"local-password-123\"}"))
                .andExpect(status().isOk()).andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        MvcResult householdResult = mvc.perform(get("/api/households").session(session)).andExpect(status().isOk()).andReturn();
        String householdId = com.jayway.jsonpath.JsonPath.read(householdResult.getResponse().getContentAsString(), "$[0].id");
        String userId = com.jayway.jsonpath.JsonPath.read(login.getResponse().getContentAsString(), "$.userId");
        return new TestUser(householdId, userId, session);
    }

    private String createAccount(TestUser user, String name, String type, String openingBalance) throws Exception {
        MvcResult result = mvc.perform(post(path(user, "/accounts")).session(user.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"" + type + "\",\"customName\":\"" + name + "\",\"currency\":\"BRL\",\"openingBalance\":" + openingBalance + "}"))
                .andExpect(status().isOk()).andReturn();
        return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String createCategory(TestUser user, String name) throws Exception {
        MvcResult result = mvc.perform(post(path(user, "/categories")).session(user.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"" + name + "\",\"kind\":\"EXPENSE\"}"))
                .andExpect(status().isOk()).andReturn();
        return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private String path(TestUser user, String suffix) {
        return "/api/households/" + user.householdId() + suffix;
    }

    private String cardPurchase(String cardAccount, String categoryId, String amount) {
        return """
                {"accountId":"%s","transactionDate":"2026-12-20","descriptionOriginal":"COMPRA CARTAO","amount":%s,"currency":"BRL","type":"CARD_PURCHASE","status":"POSTED","categoryId":"%s","source":"MANUAL","postings":[{"accountId":"%s","balanceDelta":%s}]}
                """
                .formatted(cardAccount, amount, categoryId, cardAccount, amount);
    }

    private String cardPayment(String bankAccount, String cardAccount, String amount) {
        return """
                {"accountId":"%s","transactionDate":"2026-12-21","descriptionOriginal":"PAGAMENTO FATURA","amount":%s,"currency":"BRL","type":"CARD_BILL_PAYMENT","status":"POSTED","source":"MANUAL","postings":[{"accountId":"%s","balanceDelta":-%s},{"accountId":"%s","balanceDelta":-%s}]}
                """
                .formatted(bankAccount, amount, bankAccount, amount, cardAccount, amount);
    }

    private String expense(String accountId, String categoryId, String amount) {
        return """
                {"accountId":"%s","transactionDate":"2026-12-22","descriptionOriginal":"COMPRA MERCADO 0042","amount":%s,"currency":"BRL","type":"EXPENSE","status":"POSTED","categoryId":"%s","source":"MANUAL","postings":[{"accountId":"%s","balanceDelta":-%s}]}
                """
                .formatted(accountId, amount, categoryId, accountId, amount);
    }

    private String income(String accountId, String amount) {
        return """
                {"accountId":"%s","transactionDate":"2026-12-22","descriptionOriginal":"SALARIO","amount":%s,"currency":"BRL","type":"INCOME","status":"POSTED","source":"MANUAL","postings":[{"accountId":"%s","balanceDelta":%s}]}
                """.formatted(accountId, amount, accountId, amount);
    }

    private String transfer(String sourceAccount, String destinationAccount, String amount) {
        return """
                {"accountId":"%s","transactionDate":"2026-12-22","descriptionOriginal":"TRANSFERENCIA PROPRIA","amount":%s,"currency":"BRL","type":"INTERNAL_TRANSFER","status":"POSTED","source":"MANUAL","postings":[{"accountId":"%s","balanceDelta":-%s},{"accountId":"%s","balanceDelta":%s}]}
                """.formatted(sourceAccount, amount, sourceAccount, amount, destinationAccount, amount);
    }

    private String refund(String accountId, String categoryId, String originalTransactionId, String amount) {
        return """
                {"accountId":"%s","transactionDate":"2026-12-22","descriptionOriginal":"ESTORNO CARTAO","amount":%s,"currency":"BRL","type":"REFUND","status":"POSTED","categoryId":"%s","source":"MANUAL","reversalOfTransactionId":"%s","postings":[{"accountId":"%s","balanceDelta":-%s}]}
                """.formatted(accountId, amount, categoryId, originalTransactionId, accountId, amount);
    }

    private String reversal(String accountId, String originalTransactionId, String amount) {
        return """
                {"accountId":"%s","transactionDate":"2026-12-23","descriptionOriginal":"ESTORNO TRANSACAO","amount":%s,"currency":"BRL","type":"REVERSAL","status":"POSTED","source":"MANUAL","reversalOfTransactionId":"%s","postings":[{"accountId":"%s","balanceDelta":%s}]}
                """.formatted(accountId, amount, originalTransactionId, accountId, amount);
    }

    private record TestUser(String householdId, String userId, MockHttpSession session) {}
}
