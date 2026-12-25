package com.financialos;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import com.financialos.identity.UserRepository;
import com.financialos.household.HouseholdRepository;
import com.financialos.household.HouseholdMemberRepository;
import com.financialos.finance.FinancialAccountRepository;
import com.financialos.finance.TransactionCategoryRepository;
import com.financialos.finance.MerchantRepository;
import com.financialos.finance.FinancialTransactionRepository;
import com.financialos.finance.TransactionPostingRepository;
import com.financialos.finance.TransactionChangeAuditRepository;
import com.financialos.importing.ImportBatchRepository;
import com.financialos.importing.ImportProfileRepository;
import com.financialos.importing.ImportRecordRepository;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FoundationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired HouseholdRepository households;
    @Autowired HouseholdMemberRepository members;
    @Autowired FinancialAccountRepository financialAccounts;
    @Autowired TransactionCategoryRepository categories;
    @Autowired MerchantRepository merchants;
    @Autowired FinancialTransactionRepository financialTransactions;
    @Autowired TransactionPostingRepository postings;
    @Autowired TransactionChangeAuditRepository transactionAudits;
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
        transactionAudits.deleteAll();
        postings.deleteAll();
        financialTransactions.deleteAll();
        merchants.deleteAll();
        categories.deleteAll();
        financialAccounts.deleteAll();
        members.deleteAll();
        users.deleteAll();
        households.deleteAll();
    }

    @Test
    void healthIsPublicAndReportsDatabaseUp() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void registrationCreatesOwnerHouseholdAndPasswordIsNotReturned() throws Exception {
        MvcResult registration = mvc.perform(post("/api/auth/register")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"owner@example.local","password":"local-password-123","householdName":"Casa"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("owner@example.local"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andReturn();

        MvcResult login = mvc.perform(post("/api/auth/login")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"owner@example.local","password":"local-password-123"}
                                """))
                .andExpect(status().isOk())
                .andReturn();

        mvc.perform(get("/api/households").session((org.springframework.mock.web.MockHttpSession) login.getRequest().getSession(false)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Casa"))
                .andExpect(jsonPath("$[0].role").value("OWNER"));
    }

    @Test
    void householdDataRequiresAuthenticationAndMembership() throws Exception {
        mvc.perform(get("/api/households")).andExpect(status().isUnauthorized());

        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"first@example.local\",\"password\":\"first-password-123\",\"householdName\":\"Primeira\"}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"second@example.local\",\"password\":\"second-password-123\",\"householdName\":\"Segunda\"}"))
                .andExpect(status().isCreated());

        MvcResult firstLogin = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"first@example.local\",\"password\":\"first-password-123\"}"))
                .andExpect(status().isOk()).andReturn();
        MvcResult secondLogin = mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"second@example.local\",\"password\":\"second-password-123\"}"))
                .andExpect(status().isOk()).andReturn();

        MvcResult secondHousehold = mvc.perform(get("/api/households")
                        .session((org.springframework.mock.web.MockHttpSession) secondLogin.getRequest().getSession(false)))
                .andExpect(status().isOk()).andReturn();
        String householdId = com.jayway.jsonpath.JsonPath.read(secondHousehold.getResponse().getContentAsString(), "$[0].id");

        mvc.perform(get("/api/households/" + householdId)
                        .session((org.springframework.mock.web.MockHttpSession) firstLogin.getRequest().getSession(false)))
                .andExpect(status().isNotFound());
    }

    @Test
    void duplicateEmailAndInvalidCredentialsAreRejected() throws Exception {
        String registration = "{\"email\":\"dupe@example.local\",\"password\":\"dupe-password-123\",\"householdName\":\"Casa\"}";
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(registration))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(registration))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"dupe@example.local\",\"password\":\"incorrect-password\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void stateChangingRequestsRequireCsrfToken() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"csrf@example.local\",\"password\":\"csrf-password-123\",\"householdName\":\"Casa\"}"))
                .andExpect(status().isForbidden());
    }
}
