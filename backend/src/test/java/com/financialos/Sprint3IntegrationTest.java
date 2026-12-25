package com.financialos;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.financialos.finance.*;
import com.financialos.household.*;
import com.financialos.identity.*;
import com.financialos.importing.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class Sprint3IntegrationTest {
 @Autowired MockMvc mvc; @Autowired UserRepository users; @Autowired HouseholdRepository households;
 @Autowired HouseholdMemberRepository members; @Autowired FinancialAccountRepository accounts;
 @Autowired FinancialTransactionRepository transactions; @Autowired TransactionPostingRepository postings;
 @Autowired TransactionChangeAuditRepository audits; @Autowired ImportRecordRepository records; @Autowired ImportBatchRepository batches;
 @Autowired ImportProfileRepository profiles; @Autowired JdbcTemplate jdbc;
 @Autowired OfxImportService ofxService;
 @BeforeEach void clear(){
  jdbc.update("delete from financial_transfer_match"); jdbc.update("delete from financial_reconciliation_item");
  jdbc.update("delete from credit_card_statement_payment"); jdbc.update("delete from credit_card_statement_purchase");
  jdbc.update("delete from credit_card_statement"); jdbc.update("delete from financial_snapshot");
  records.deleteAll(); batches.deleteAll(); profiles.deleteAll(); audits.deleteAll(); postings.deleteAll(); transactions.deleteAll();
  accounts.deleteAll(); members.deleteAll(); users.deleteAll(); households.deleteAll();
 }
 @Test void importsSgmlOfxAndRejectsInvalidPayloadWithoutCreatingTransactions() throws Exception {
  UserHousehold u=user("s3-ofx@example.local"); String account=account(u,"CURRENT","100.00");
  String ofx=""" 
   OFXHEADER:100\nDATA:OFXSGML\nVERSION:102\nENCODING:USASCII\nCHARSET:1252\n\n<OFX><BANKMSGSRSV1><STMTRS><CURDEF>BRL<BANKACCTFROM><BANKID>001<ACCTID>123</BANKACCTFROM><BANKTRANLIST><STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20261220<TRNAMT>-25.50<FITID>FIT-ABC<NAME>PADARIA<MEMO>PÃO DA MANHÃ</STMTTRN></BANKTRANLIST><LEDGERBAL><BALAMT>74.50<DTASOF>20261220120000</LEDGERBAL></STMTRS></BANKMSGSRSV1></OFX>
   """.strip();
  MvcResult preview=mvc.perform(multipart(path(u,"/imports/ofx/preview")).file(new MockMultipartFile("file","statement.ofx","application/octet-stream",ofx.getBytes(java.nio.charset.Charset.forName("windows-1252")))).param("accountId",account).session(u.session()).with(csrf())).andExpect(status().isCreated()).andExpect(jsonPath("$.format").value("OFX")).andExpect(jsonPath("$.status").value("PREVIEWED")).andExpect(jsonPath("$.sample[0].descriptionOriginal").value("PÃO DA MANHÃ")).andReturn();
  String batch=json(preview,"$.id"); mvc.perform(post(path(u,"/imports/ofx/"+batch+"/confirm")).session(u.session()).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.importedRows").value(1));
  mvc.perform(get(path(u,"/transactions")).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$[0].externalId").value("FIT-ABC"));
  String invalid="<OFX><BANKMSGSRSV1><STMTRS><BANKTRANLIST><STMTTRN><TRNTYPE>DEBIT<DTPOSTED>bad<TRNAMT>-2.00</STMTTRN></BANKTRANLIST></STMTRS></BANKMSGSRSV1></OFX>";
  mvc.perform(multipart(path(u,"/imports/ofx/preview")).file(new MockMultipartFile("file","bad.ofx","text/plain",invalid.getBytes())).param("accountId",account).session(u.session()).with(csrf())).andExpect(status().isCreated()).andExpect(jsonPath("$.sample[0].status").value("INVALID"));
 }
 @Test void csvAndOfxShareExternalIdDeduplication() throws Exception {
  UserHousehold u=user("s3-cross-source@example.local");String a=account(u,"CURRENT","0.00");
  MvcResult pr=mvc.perform(post(path(u,"/import-profiles")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
    .content("{\"name\":\"Banco\",\"accountId\":\""+a+"\",\"delimiter\":\";\",\"decimalSeparator\":\",\",\"groupingSeparator\":\".\",\"dateFormat\":\"dd/MM/yyyy\",\"signConvention\":\"NEGATIVE_IS_DEBIT\",\"columnMapping\":{\"date\":\"Data\",\"description\":\"Descricao\",\"amount\":\"Valor\",\"externalId\":\"Id\"}}")).andExpect(status().isOk()).andReturn();
  String profile=json(pr,"$.id");String csv="Data;Descricao;Valor;Id\n20/12/2026;PADARIA;-25,50;FIT-ABC\n";
  MvcResult cp=mvc.perform(multipart(path(u,"/imports/csv/preview")).file(new MockMultipartFile("file","bank.csv","text/csv",csv.getBytes())).param("accountId",a).param("profileId",profile).session(u.session()).with(csrf())).andExpect(status().isCreated()).andReturn();
  mvc.perform(post(path(u,"/imports/"+json(cp,"$.id")+"/confirm")).session(u.session()).with(csrf())).andExpect(status().isOk());
  String ofx="OFXHEADER:100\nDATA:OFXSGML\nVERSION:102\n<OFX><BANKMSGSRSV1><STMTRS><CURDEF>BRL<BANKTRANLIST><STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20261220<TRNAMT>-25.50<FITID>FIT-ABC<MEMO>PADARIA</STMTTRN></BANKTRANLIST></STMTRS></BANKMSGSRSV1></OFX>";
  mvc.perform(multipart(path(u,"/imports/ofx/preview")).file(new MockMultipartFile("file","bank.ofx","text/plain",ofx.getBytes())).param("accountId",a).session(u.session()).with(csrf())).andExpect(status().isCreated()).andExpect(jsonPath("$.sample[0].status").value("DUPLICATE"));
  assertEquals(1,transactions.count());
 }
 @Test void concurrentConfirmationOfSameOfxBatchIsIdempotent() throws Exception {
  UserHousehold u=user("s3-concurrent@example.local");String a=account(u,"CURRENT","0.00");
  String ofx="OFXHEADER:100\nDATA:OFXSGML\nVERSION:102\n<OFX><BANKMSGSRSV1><STMTRS><CURDEF>BRL<BANKTRANLIST><STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20261220<TRNAMT>-8.25<FITID>ONCE<MEMO>COFFEE SHOP</STMTTRN></BANKTRANLIST></STMTRS></BANKMSGSRSV1></OFX>";
  MvcResult preview=mvc.perform(multipart(path(u,"/imports/ofx/preview")).file(new MockMultipartFile("file","one.ofx","text/plain",ofx.getBytes())).param("accountId",a).session(u.session()).with(csrf())).andExpect(status().isCreated()).andReturn();
  UUID h=UUID.fromString(u.household()), batch=UUID.fromString(json(preview,"$.id"));var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
  try{Callable<ImportBatch> action=()->{start.await();return ofxService.confirm(h,batch,java.util.Set.of());};Future<ImportBatch> one=pool.submit(action),two=pool.submit(action);start.countDown();one.get(10,TimeUnit.SECONDS);two.get(10,TimeUnit.SECONDS);}finally{pool.shutdownNow();}
  assertEquals(1,transactions.count());assertEquals(ImportBatchStatus.CONFIRMED,batches.findByHouseholdIdAndId(h,batch).orElseThrow().getStatus());
 }
 @Test void failedOfxConfirmationRollsBackAllCreatedTransactions() throws Exception {
  UserHousehold u=user("s3-rollback@example.local");String a=account(u,"CURRENT","0.00");
  String ofx="OFXHEADER:100\nDATA:OFXSGML\nVERSION:102\n<OFX><BANKMSGSRSV1><STMTRS><CURDEF>BRL<BANKTRANLIST>"+
    "<STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20261220<TRNAMT>-8.25<FITID>ROLL-1<MEMO>GOOD ROW</STMTTRN>"+
    "<STMTTRN><TRNTYPE>DEBIT<DTPOSTED>20261221<TRNAMT>-4.00<FITID>ROLL-2<MEMO>FAIL_SENTINEL</STMTTRN>"+
    "</BANKTRANLIST></STMTRS></BANKMSGSRSV1></OFX>";
  MvcResult preview=mvc.perform(multipart(path(u,"/imports/ofx/preview")).file(new MockMultipartFile("file","rollback.ofx","text/plain",ofx.getBytes())).param("accountId",a).session(u.session()).with(csrf())).andExpect(status().isCreated()).andReturn();
  String batch=json(preview,"$.id");jdbc.execute("CREATE OR REPLACE FUNCTION test_fail_ofx_confirmation() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.description_original = 'FAIL_SENTINEL' THEN RAISE EXCEPTION 'injected test failure'; END IF; RETURN NEW; END $$");
  jdbc.execute("DROP TRIGGER IF EXISTS test_fail_ofx_confirmation_trigger ON financial_transaction");jdbc.execute("CREATE TRIGGER test_fail_ofx_confirmation_trigger BEFORE INSERT ON financial_transaction FOR EACH ROW EXECUTE FUNCTION test_fail_ofx_confirmation()");
  try{assertThrows(jakarta.servlet.ServletException.class,()->mvc.perform(post(path(u,"/imports/ofx/"+batch+"/confirm")).session(u.session()).with(csrf())).andReturn());
   assertEquals(0,transactions.count());assertEquals(ImportBatchStatus.PREVIEWED,batches.findByHouseholdIdAndId(UUID.fromString(u.household()),UUID.fromString(batch)).orElseThrow().getStatus());
  }finally{jdbc.execute("DROP TRIGGER IF EXISTS test_fail_ofx_confirmation_trigger ON financial_transaction");jdbc.execute("DROP FUNCTION IF EXISTS test_fail_ofx_confirmation()");}
 }
 @Test void snapshotsReconcileAsOfAndRemainHouseholdScoped() throws Exception {
  UserHousehold u=user("s3-snapshot@example.local");UserHousehold other=user("s3-other@example.local");String a=account(u,"CURRENT","100.00");String foreign=account(other,"CURRENT","0.00");
  transaction(u,a,"EXPENSE","10.00","-10.00","2026-12-01","Compra mercado");
  MvcResult created=mvc.perform(post(path(u,"/accounts/"+a+"/snapshots")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"observedAt\":\"2026-12-02T12:00:00Z\",\"reportedBalance\":\"95.00\"}")).andExpect(status().isOk()).andReturn();
  String id=json(created,"$.id");mvc.perform(get(path(u,"/accounts/"+a+"/snapshots/"+id+"/reconciliation")).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$.calculatedBalance").value(90.0)).andExpect(jsonPath("$.difference").value(5.0)).andExpect(jsonPath("$.absoluteDifference").value(5.0));
  mvc.perform(get(path(other,"/accounts/"+foreign+"/snapshots/"+id+"/reconciliation")).session(other.session())).andExpect(status().isNotFound());
  mvc.perform(post(path(u,"/accounts/"+a+"/snapshots")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"observedAt\":\"2026-12-03T12:00:00Z\",\"reportedBalance\":\"90.00\"}")).andExpect(status().isOk());
  mvc.perform(get(path(u,"/accounts/"+a+"/snapshots")).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
 }
 @Test void cardStatementLinksPurchaseAndAcceptsPartialThenFullPaymentOnce() throws Exception {
  UserHousehold u=user("s3-card@example.local");String bank=account(u,"CURRENT","1000.00");String card=account(u,"CREDIT_CARD","0.00");
  String purchase=transaction(u,card,"CARD_PURCHASE","100.00","100.00","2026-12-05","COMPRA FARMACIA");
  MvcResult sr=mvc.perform(post(path(u,"/card-statements")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"accountId\":\""+card+"\",\"periodStart\":\"2026-11-10\",\"periodEnd\":\"2026-12-10\",\"closingDate\":\"2026-12-10\",\"dueDate\":\"2026-12-20\",\"balance\":100.00}")).andExpect(status().isOk()).andReturn();
  String statement=json(sr,"$.id");mvc.perform(post(path(u,"/card-statements/"+statement+"/purchases/"+purchase)).session(u.session()).with(csrf())).andExpect(status().isOk());
  mvc.perform(post(path(u,"/card-statements/"+statement+"/payments")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"bankAccountId\":\""+bank+"\",\"date\":\"2026-12-15\",\"amount\":40.00}")).andExpect(status().isOk());
  mvc.perform(get(path(u,"/card-statements?accountId="+card)).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("PARTIALLY_PAID"));
  mvc.perform(post(path(u,"/card-statements/"+statement+"/payments")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"bankAccountId\":\""+bank+"\",\"date\":\"2026-12-20\",\"amount\":60.00}")).andExpect(status().isOk());
  mvc.perform(get(path(u,"/card-statements?accountId="+card)).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("PAID"));
  mvc.perform(get(path(u,"/transactions/summary")).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$.netPostedExpenses").value(100.0));
 }
 @Test void ownTransferRequiresConfirmationAndCreatesNoIncomeExpense() throws Exception {
  UserHousehold u=user("s3-transfer@example.local");String a=account(u,"CURRENT","100.00");String b=account(u,"SAVINGS","0.00");
  transaction(u,a,"EXPENSE","30.00","-30.00","2026-12-01","Transferencia para reserva");transaction(u,b,"INCOME","30.00","30.00","2026-12-02","Transferencia da conta corrente");
  transaction(u,a,"EXPENSE","75.00","-75.00","2026-12-03","Pagamento mercado sem par");
  MvcResult sr=mvc.perform(post(path(u,"/transfer-matches/suggest")).session(u.session()).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andReturn();
  String match=json(sr,"$[0].id");mvc.perform(post(path(u,"/transfer-matches/"+match+"/confirm")).session(u.session()).with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED")).andExpect(jsonPath("$.transferTransactionId").exists());
  mvc.perform(get(path(u,"/transactions/summary")).session(u.session())).andExpect(status().isOk()).andExpect(jsonPath("$.netPostedExpenses").value(75.0));
 }
 @Test void rejectsFinancialAmountsOutsideNumeric19Scale4() throws Exception {
  UserHousehold u=user("s3-precision@example.local");
  mvc.perform(post(path(u,"/accounts")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
   .content("{\"type\":\"CURRENT\",\"customName\":\"Too large\",\"currency\":\"BRL\",\"openingBalance\":1000000000000000.00}"))
   .andExpect(status().isBadRequest());
 }
 private UserHousehold user(String email)throws Exception{
  mvc.perform(post("/api/auth/register").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\""+email+"\",\"password\":\"local-password-123\",\"householdName\":\"Casa\"}")).andExpect(status().isCreated());
  MvcResult login=mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"email\":\""+email+"\",\"password\":\"local-password-123\"}")).andExpect(status().isOk()).andReturn();MockHttpSession session=(MockHttpSession)login.getRequest().getSession(false);
  MvcResult hh=mvc.perform(get("/api/households").session(session)).andReturn();return new UserHousehold(com.jayway.jsonpath.JsonPath.read(hh.getResponse().getContentAsString(),"$[0].id"),session);
 }
 private String account(UserHousehold u,String type,String balance)throws Exception{MvcResult r=mvc.perform(post(path(u,"/accounts")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"type\":\""+type+"\",\"customName\":\""+type+"\",\"currency\":\"BRL\",\"openingBalance\":"+balance+"}")).andExpect(status().isOk()).andReturn();return json(r,"$.id");}
 private String transaction(UserHousehold u,String a,String type,String amount,String delta,String date,String description)throws Exception{String body="{\"accountId\":\""+a+"\",\"transactionDate\":\""+date+"\",\"descriptionOriginal\":\""+description+"\",\"descriptionNormalized\":\""+description.toLowerCase()+"\",\"amount\":"+amount+",\"currency\":\"BRL\",\"type\":\""+type+"\",\"status\":\"POSTED\",\"source\":\"MANUAL\",\"postings\":[{\"accountId\":\""+a+"\",\"balanceDelta\":"+delta+"}]}";MvcResult r=mvc.perform(post(path(u,"/transactions")).session(u.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andReturn();return json(r,"$.id");}
 private String path(UserHousehold u,String suffix){return "/api/households/"+u.household()+suffix;}private String json(MvcResult r,String path)throws Exception{return com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(),path);}
 private record UserHousehold(String household,MockHttpSession session){}
}
