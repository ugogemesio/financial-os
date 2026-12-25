package com.financialos;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
import com.financialos.importing.CsvImportService;
import com.financialos.importing.ImportBatchStatus;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CsvImportIntegrationTest {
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
    @Autowired CsvImportService csvImports;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void clearDatabase() {
        jdbc.update("delete from financial_transfer_match"); jdbc.update("delete from financial_reconciliation_item");
        jdbc.update("delete from credit_card_statement_payment"); jdbc.update("delete from credit_card_statement_purchase");
        jdbc.update("delete from credit_card_statement"); jdbc.update("delete from financial_snapshot");
        importRecords.deleteAll(); importBatches.deleteAll(); importProfiles.deleteAll();
        audits.deleteAll(); postings.deleteAll(); transactions.deleteAll(); merchants.deleteAll();
        categories.deleteAll(); accounts.deleteAll(); members.deleteAll(); users.deleteAll(); households.deleteAll();
    }

    @Test
    void previewsBrazilianCsvAndConfirmationCreatesQueryableExpense() throws Exception {
        TestUser user = user("csv-ok@example.local");
        String account = account(user, "CURRENT");
        String profile = profile(user, account, ";", ",", ".", "dd/MM/yyyy",
                "NEGATIVE_IS_DEBIT", "Data", "Descrição", "Valor", "Id", true);
        String csv = "Data;Descrição;Valor;Id\n21/12/2026;MERCADO CENTRAL;-1.234,56;bank-1\n";
        MvcResult preview = preview(user, account, profile, "mercado.csv", csv);
        String batch = json(preview, "$.id");
        assertJson(preview, "$.status", "PREVIEWED");
        assertJson(preview, "$.sample[0].transactionDate", "2026-12-21");
        assertJson(preview, "$.sample[0].amount", 1234.56);
        mvc.perform(post(path(user, "/imports/" + batch + "/confirm")).session(user.session()).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.importedRows").value(1));
        mvc.perform(get(path(user, "/transactions")).session(user.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].source").value("CSV"))
                .andExpect(jsonPath("$[0].descriptionOriginal").value("MERCADO CENTRAL"))
                .andExpect(jsonPath("$[0].amount").value(1234.56))
                .andExpect(jsonPath("$[0].postings[0].balanceDelta").value(-1234.56));
    }

    @Test
    void supportsCommaDelimiterAndIsoDateProfile() throws Exception {
        TestUser user = user("csv-iso@example.local"); String account = account(user, "CURRENT");
        String profile = profile(user, account, ",", ".", null, "yyyy-MM-dd",
                "NEGATIVE_IS_DEBIT", "Date", "Description", "Amount", null, false);
        MvcResult preview = preview(user, account, profile, "iso.csv", "Date,Description,Amount\n2026-12-22,Salary,250.00\n");
        assertJson(preview, "$.sample[0].transactionDate", "2026-12-22");
        assertJson(preview, "$.sample[0].transactionType", "INCOME");
    }

    @Test
    void emptyFileAndInvalidRowsAreReportedWithoutCreatingTransactions() throws Exception {
        TestUser user = user("csv-invalid@example.local"); String account = account(user, "CURRENT");
        String profile = profile(user, account, ";", ",", ".", "dd/MM/yyyy",
                "NEGATIVE_IS_DEBIT", "Data", "Descrição", "Valor", null, false);
        MvcResult empty = preview(user, account, profile, "empty.csv", "");
        assertJson(empty, "$.status", "FAILED");
        MvcResult invalid = preview(user, account, profile, "invalid.csv",
                "Data;Descrição;Valor\n31/02/2026;Data inválida;-10,00\n21/12/2026;Valor inválido;abc\n");
        assertJson(invalid, "$.invalidRows", 2);
        mvc.perform(get(path(user, "/imports/" + json(invalid, "$.id") + "/records")).session(user.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("INVALID"))
                .andExpect(jsonPath("$[1].rawFields.Valor").value("abc"));
        mvc.perform(get(path(user, "/transactions")).session(user.session())).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void repeatedFileIsIdempotentAndSimilarRowsAreFlagged() throws Exception {
        TestUser user = user("csv-dupes@example.local"); String account = account(user, "CURRENT");
        String profile = profile(user, account, ",", ".", null, "yyyy-MM-dd",
                "NEGATIVE_IS_DEBIT", "Date", "Description", "Amount", null, false);
        String first = "Date,Description,Amount\n2026-12-20,Market,-25.00\n";
        MvcResult original = preview(user, account, profile, "a.csv", first);
        confirm(user, json(original, "$.id"));
        MvcResult repeat = preview(user, account, profile, "same-name-different-upload.csv", first);
        assertJson(repeat, "$.duplicateRows", 1);
        confirm(user, json(repeat, "$.id"));
        MvcResult similar = preview(user, account, profile, "different.csv",
                "Date,Description,Amount,Note\n2026-12-20,Market,-25.00,another file\n");
        assertJson(similar, "$.sample[0].status", "POSSIBLE_DUPLICATE");
        confirm(user, json(similar, "$.id"));
        mvc.perform(get(path(user, "/transactions")).session(user.session())).andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
        MvcResult transactionList = mvc.perform(get(path(user, "/transactions")).session(user.session())).andReturn();
        assertJson(transactionList, "$.length()", 1);
    }

    @Test
    void conflictingExternalIdentifierIsRejectedWithoutChangingExistingTransaction() throws Exception {
        TestUser user = user("csv-id-conflict@example.local"); String account = account(user, "CURRENT");
        String profile = profile(user, account, ";", ",", ".", "dd/MM/yyyy",
                "NEGATIVE_IS_DEBIT", "Data", "Descrição", "Valor", "Id", true);
        MvcResult first = preview(user, account, profile, "first.csv",
                "Data;Descrição;Valor;Id\n21/12/2026;Mercado;-10,00;same-bank-id\n");
        confirm(user, json(first, "$.id"));
        MvcResult conflict = preview(user, account, profile, "conflict.csv",
                "Data;Descrição;Valor;Id\n22/12/2026;Outro lançamento;-99,00;same-bank-id\n");
        assertJson(conflict, "$.invalidRows", 1);
        mvc.perform(get(path(user, "/imports/" + json(conflict, "$.id") + "/records")).session(user.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].errorCode").value("EXTERNAL_ID_CONFLICT"));
        confirm(user, json(conflict, "$.id"));
        mvc.perform(get(path(user, "/transactions")).session(user.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isArray());
        MvcResult transactions = mvc.perform(get(path(user, "/transactions")).session(user.session())).andReturn();
        assertJson(transactions, "$.length()", 1);
    }

    @Test
    void cancellationLeavesTransactionsUntouchedAndHouseholdIsolationIsEnforced() throws Exception {
        TestUser owner = user("csv-owner@example.local"); String account = account(owner, "CURRENT");
        String profile = profile(owner, account, ";", ",", ".", "dd/MM/yyyy",
                "NEGATIVE_IS_DEBIT", "Data", "Descrição", "Valor", null, false);
        MvcResult preview = preview(owner, account, profile, "cancel.csv", "Data;Descrição;Valor\n21/12/2026;Mercado;-1,00\n");
        String batch = json(preview, "$.id");
        mvc.perform(post(path(owner, "/imports/" + batch + "/cancel")).session(owner.session()).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(get(path(owner, "/transactions")).session(owner.session())).andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        TestUser other = user("csv-other@example.local"); String otherAccount = account(other, "CURRENT");
        String otherProfile = profile(other, otherAccount, ";", ",", ".", "dd/MM/yyyy",
                "NEGATIVE_IS_DEBIT", "Data", "Descrição", "Valor", null, false);
        mvc.perform(multipart("/api/households/" + owner.householdId() + "/imports/csv/preview")
                        .file(file("Data;Descrição;Valor\n21/12/2026;Mercado;-1,00\n"))
                        .param("accountId", otherAccount).param("profileId", otherProfile)
                        .session(owner.session()).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(get(path(owner, "/imports/" + batch)).session(other.session())).andExpect(status().isNotFound());
    }

    @Test
    void unconfirmedPreviewsDoNotBlockTheSameFileAndConfirmedReplayIsDuplicate() throws Exception {
        TestUser user = user("csv-unconfirmed-replay@example.local"); String account = account(user, "CURRENT");
        String profile = profile(user, account, ";", ",", ".", "dd/MM/yyyy",
                "NEGATIVE_IS_DEBIT", "Data", "Descrição", "Valor", null, false);
        String csv = "Data;Descrição;Valor\n21/12/2026;Mercado;-12,34\n";
        MvcResult firstPreview = preview(user, account, profile, "same.csv", csv);
        MvcResult secondPreview = preview(user, account, profile, "same.csv", csv);
        assertJson(firstPreview, "$.sample[0].status", "READY");
        assertJson(secondPreview, "$.sample[0].status", "READY");
        confirm(user, json(secondPreview, "$.id"));
        confirm(user, json(firstPreview, "$.id"));
        MvcResult replay = preview(user, account, profile, "same.csv", csv);
        assertJson(replay, "$.sample[0].status", "DUPLICATE");
        confirm(user, json(replay, "$.id"));
        assertEquals(1, transactions.count());
    }

    @Test
    void cancelledBatchDoesNotBlockReimportOfItsFile() throws Exception {
        TestUser user = user("csv-cancel-reimport@example.local"); String account = account(user, "CURRENT");
        String profile = profile(user, account, ";", ",", ".", "dd/MM/yyyy",
                "NEGATIVE_IS_DEBIT", "Data", "Descrição", "Valor", null, false);
        String csv = "Data;Descrição;Valor\n21/12/2026;Mercado;-12,34\n";
        MvcResult first = preview(user, account, profile, "cancelled.csv", csv);
        mvc.perform(post(path(user, "/imports/" + json(first, "$.id") + "/cancel"))
                        .session(user.session()).with(csrf())).andExpect(status().isOk());
        MvcResult second = preview(user, account, profile, "cancelled.csv", csv);
        assertJson(second, "$.sample[0].status", "READY");
        confirm(user, json(second, "$.id"));
        assertEquals(1, transactions.count());
    }

    @Test
    void confirmsOfTheSameBatchRunConcurrentlyAreIdempotent() throws Exception {
        TestUser user = user("csv-same-batch-race@example.local"); String account = account(user, "CURRENT");
        String profile = profile(user, account, ",", ".", null, "yyyy-MM-dd",
                "NEGATIVE_IS_DEBIT", "Date", "Description", "Amount", null, false);
        MvcResult batch = preview(user, account, profile, "race.csv",
                "Date,Description,Amount\n2026-12-21,Race debit,-10.00\n");
        String batchId = json(batch, "$.id");
        List<ImportBatchStatus> results = concurrently(
                () -> csvImports.confirm(java.util.UUID.fromString(user.householdId()), java.util.UUID.fromString(batchId), Set.of()).getStatus(),
                () -> csvImports.confirm(java.util.UUID.fromString(user.householdId()), java.util.UUID.fromString(batchId), Set.of()).getStatus());
        assertEquals(List.of(ImportBatchStatus.CONFIRMED, ImportBatchStatus.CONFIRMED), results);
        assertEquals(1, transactions.count());
    }

    @Test
    void confirmationsOfTwoBatchesWithTheSameFileRunConcurrentlyWithoutDuplicateTransactions() throws Exception {
        TestUser user = user("csv-two-batch-race@example.local"); String account = account(user, "CURRENT");
        String profile = profile(user, account, ",", ".", null, "yyyy-MM-dd",
                "NEGATIVE_IS_DEBIT", "Date", "Description", "Amount", null, false);
        String csv = "Date,Description,Amount\n2026-12-21,Race debit,-10.00\n";
        MvcResult first = preview(user, account, profile, "race-a.csv", csv);
        MvcResult second = preview(user, account, profile, "race-b.csv", csv);
        assertJson(first, "$.sample[0].status", "READY");
        assertJson(second, "$.sample[0].status", "READY");
        String firstId = json(first, "$.id"); String secondId = json(second, "$.id");
        List<ImportBatchStatus> results = concurrently(
                () -> csvImports.confirm(java.util.UUID.fromString(user.householdId()), java.util.UUID.fromString(firstId), Set.of()).getStatus(),
                () -> csvImports.confirm(java.util.UUID.fromString(user.householdId()), java.util.UUID.fromString(secondId), Set.of()).getStatus());
        assertEquals(List.of(ImportBatchStatus.CONFIRMED, ImportBatchStatus.CONFIRMED), results);
        assertEquals(1, transactions.count());
        MvcResult records = mvc.perform(get(path(user, "/imports/" + firstId + "/records")).session(user.session()))
                .andExpect(status().isOk()).andReturn();
        MvcResult secondRecords = mvc.perform(get(path(user, "/imports/" + secondId + "/records")).session(user.session()))
                .andExpect(status().isOk()).andReturn();
        int imported = "IMPORTED".equals(json(records, "$[0].status")) ? 1 : 0;
        imported += "IMPORTED".equals(json(secondRecords, "$[0].status")) ? 1 : 0;
        assertEquals(1, imported);
    }

    @Test
    void confirmationFailureRollsBackAllTransactionsInTheBatch() throws Exception {
        TestUser user = user("csv-atomic-failure@example.local"); String account = account(user, "CURRENT");
        String profile = profile(user, account, ",", ".", null, "yyyy-MM-dd",
                "NEGATIVE_IS_DEBIT", "Date", "Description", "Amount", null, false);
        MvcResult batch = preview(user, account, profile, "atomic.csv",
                "Date,Description,Amount\n2026-12-21,Good first,-10.00\n2026-12-22,FAIL_SENTINEL,-20.00\n");
        jdbc.execute("CREATE OR REPLACE FUNCTION test_fail_csv_confirmation() RETURNS trigger LANGUAGE plpgsql AS $$ " +
                "BEGIN IF NEW.description_original = 'FAIL_SENTINEL' THEN RAISE EXCEPTION 'injected test failure'; END IF; RETURN NEW; END $$");
        jdbc.execute("DROP TRIGGER IF EXISTS test_fail_csv_confirmation_trigger ON financial_transaction");
        jdbc.execute("CREATE TRIGGER test_fail_csv_confirmation_trigger BEFORE INSERT ON financial_transaction " +
                "FOR EACH ROW EXECUTE FUNCTION test_fail_csv_confirmation()");
        try {
            assertThrows(jakarta.servlet.ServletException.class, () -> mvc.perform(
                    post(path(user, "/imports/" + json(batch, "$.id") + "/confirm"))
                            .session(user.session()).with(csrf())).andReturn());
            assertEquals(0, transactions.count());
            MvcResult unchanged = mvc.perform(get(path(user, "/imports/" + json(batch, "$.id")))
                            .session(user.session())).andExpect(status().isOk()).andReturn();
            assertJson(unchanged, "$.status", "PREVIEWED");
        } finally {
            jdbc.execute("DROP TRIGGER IF EXISTS test_fail_csv_confirmation_trigger ON financial_transaction");
            jdbc.execute("DROP FUNCTION IF EXISTS test_fail_csv_confirmation()");
        }
    }

    @Test
    void numericParserEnforcesNumeric19Scale4AndConfiguredGrouping() throws Exception {
        TestUser user = user("csv-precision@example.local"); String account = account(user, "CURRENT");
        String profile = profile(user, account, ";", ",", ".", "dd/MM/yyyy",
                "NEGATIVE_IS_DEBIT", "Data", "Descrição", "Valor", null, false);
        String csv = "Data;Descrição;Valor\n"
                + "21/12/2026;Agrupado curto;-1.234,56\n"
                + "21/12/2026;Agrupado longo;-12.345,67\n"
                + "21/12/2026;Limite;-999999999999999,9999\n"
                + "21/12/2026;Científico inteiro;-1e3\n"
                + "21/12/2026;Científico decimal;-1e-4\n"
                + "21/12/2026;Grupo malformado;-1.2.3,45\n"
                + "21/12/2026;Decimal repetido;-1,2,3\n"
                + "21/12/2026;Inteiro excedido;-1000000000000000\n"
                + "21/12/2026;Escala excedida;-1,00001\n"
                + "21/12/2026;Expoente inteiro excedido;-1e16\n"
                + "21/12/2026;Expoente decimal excedido;-1e-5\n";
        MvcResult batch = preview(user, account, profile, "precision.csv", csv);
        assertJson(batch, "$.totalRows", 11);
        assertJson(batch, "$.invalidRows", 6);
        assertJson(batch, "$.sample[0].amount", 1234.56);
        assertJson(batch, "$.sample[1].amount", 12345.67);
        assertJson(batch, "$.sample[2].amount", 999999999999999.9999);
        assertJson(batch, "$.sample[3].amount", 1000);
        assertJson(batch, "$.sample[4].amount", 0.0001);
        confirm(user, json(batch, "$.id"));
        assertEquals(5, transactions.count());
    }

    private TestUser user(String email) throws Exception {
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"local-password-123\",\"householdName\":\"Casa\"}"))
                .andExpect(status().isCreated());
        MvcResult login = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"local-password-123\"}"))
                .andExpect(status().isOk()).andReturn();
        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        MvcResult homes = mvc.perform(get("/api/households").session(session)).andExpect(status().isOk()).andReturn();
        return new TestUser(json(homes, "$[0].id"), session);
    }

    private String account(TestUser user, String type) throws Exception {
        MvcResult result = mvc.perform(post(path(user, "/accounts")).session(user.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"" + type + "\",\"customName\":\"Conta\",\"currency\":\"BRL\",\"openingBalance\":500.00}"))
                .andExpect(status().isOk()).andReturn();
        return json(result, "$.id");
    }

    private String profile(TestUser user, String account, String delimiter, String decimal, String grouping,
            String dateFormat, String sign, String dateColumn, String descriptionColumn, String amountColumn,
            String externalIdColumn, boolean includeExternalId) throws Exception {
        String mapping = "\"date\":\"" + dateColumn + "\",\"description\":\"" + descriptionColumn + "\",\"amount\":\"" + amountColumn + "\"";
        if (includeExternalId) mapping += ",\"externalId\":\"" + externalIdColumn + "\"";
        String body = "{\"name\":\"Perfil CSV\",\"accountId\":\"" + account + "\",\"delimiter\":\"" + delimiter
                + "\",\"decimalSeparator\":\"" + decimal + "\",\"groupingSeparator\":"
                + (grouping == null ? "null" : "\"" + grouping + "\"") + ",\"dateFormat\":\"" + dateFormat
                + "\",\"signConvention\":\"" + sign + "\",\"columnMapping\":{" + mapping + "}}";
        MvcResult result = mvc.perform(post(path(user, "/import-profiles")).session(user.session()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
        return json(result, "$.id");
    }

    private MvcResult preview(TestUser user, String account, String profile, String filename, String csv) throws Exception {
        return mvc.perform(multipart(path(user, "/imports/csv/preview")).file(file(filename, csv))
                        .param("accountId", account).param("profileId", profile).session(user.session()).with(csrf()))
                .andExpect(status().isCreated()).andReturn();
    }
    private MockMultipartFile file(String filename, String csv) { return new MockMultipartFile("file", filename, "text/csv", csv.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    private MockMultipartFile file(String csv) { return file("extrato.csv", csv); }
    private void confirm(TestUser user, String batch) throws Exception {
        mvc.perform(post(path(user, "/imports/" + batch + "/confirm")).session(user.session()).with(csrf())).andExpect(status().isOk());
    }
    private String path(TestUser user, String suffix) { return "/api/households/" + user.householdId() + suffix; }
    private String json(MvcResult result, String expression) throws Exception { return com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), expression); }
    private void assertJson(MvcResult result, String expression, Object expected) throws Exception {
        Object actual = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), expression);
        if (expected instanceof Number expectedNumber && actual instanceof Number actualNumber) {
            assertEquals(expectedNumber.doubleValue(), actualNumber.doubleValue(), 0.00001);
        } else {
            assertEquals(expected, actual);
        }
    }
    private <T> List<T> concurrently(Callable<T> first, Callable<T> second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<T> gatedFirst = () -> { ready.countDown(); start.await(); return first.call(); };
            Callable<T> gatedSecond = () -> { ready.countDown(); start.await(); return second.call(); };
            Future<T> firstResult = executor.submit(gatedFirst);
            Future<T> secondResult = executor.submit(gatedSecond);
            if (!ready.await(5, TimeUnit.SECONDS)) throw new AssertionError("Concurrent calls did not become ready");
            start.countDown();
            return List.of(firstResult.get(10, TimeUnit.SECONDS), secondResult.get(10, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }
    private record TestUser(String householdId, MockHttpSession session) {}
}
