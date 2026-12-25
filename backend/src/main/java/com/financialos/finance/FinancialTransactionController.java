package com.financialos.finance;

import com.financialos.identity.User;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/households/{householdId}/transactions")
public class FinancialTransactionController {
    private final FinancialCoreAccess access;
    private final FinancialCoreService core;
    private final TransactionPostingRepository postings;

    public FinancialTransactionController(FinancialCoreAccess access, FinancialCoreService core,
            TransactionPostingRepository postings) {
        this.access = access;
        this.core = core;
        this.postings = postings;
    }

    @GetMapping
    public List<TransactionResponse> list(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        List<FinancialTransaction> items = core.transactions(householdId);
        Map<UUID, List<TransactionPosting>> byTransaction = postings.findAllByHouseholdIdAndTransactionIdIn(
                        householdId, items.stream().map(FinancialTransaction::getId).toList()).stream()
                .collect(Collectors.groupingBy(p -> p.getTransaction().getId()));
        return items.stream().map(item -> TransactionResponse.from(item,
                byTransaction.getOrDefault(item.getId(), List.of()))).toList();
    }

    @GetMapping("/summary")
    public ExpenseSummary summary(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        return new ExpenseSummary(core.netPostedExpenses(householdId));
    }

    @PostMapping
    public TransactionResponse create(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal,
            @Valid @RequestBody TransactionRequest request) {
        access.requireMember(householdId, principal.getUsername(), true);
        FinancialTransaction transaction = core.createTransaction(householdId, request.toCommand());
        return TransactionResponse.from(transaction, core.postings(householdId, transaction.getId()));
    }

    @PatchMapping("/{transactionId}/category")
    public TransactionResponse changeCategory(@PathVariable UUID householdId, @PathVariable UUID transactionId,
            @AuthenticationPrincipal UserDetails principal, @RequestBody CategoryChangeRequest request) {
        User actor = access.requireMember(householdId, principal.getUsername(), true);
        FinancialTransaction transaction = core.changeCategory(householdId, transactionId, request.categoryId(), actor);
        return TransactionResponse.from(transaction, core.postings(householdId, transactionId));
    }

    @PatchMapping("/{transactionId}/merchant")
    public TransactionResponse changeMerchant(@PathVariable UUID householdId, @PathVariable UUID transactionId,
            @AuthenticationPrincipal UserDetails principal, @RequestBody MerchantChangeRequest request) {
        User actor = access.requireMember(householdId, principal.getUsername(), true);
        FinancialTransaction transaction = core.changeMerchant(householdId, transactionId, request.merchantId(), actor);
        return TransactionResponse.from(transaction, core.postings(householdId, transactionId));
    }

    @PatchMapping("/{transactionId}/amount")
    public TransactionResponse changeAmount(@PathVariable UUID householdId, @PathVariable UUID transactionId,
            @AuthenticationPrincipal UserDetails principal, @Valid @RequestBody AmountChangeRequest request) {
        User actor = access.requireMember(householdId, principal.getUsername(), true);
        FinancialTransaction transaction = core.changeAmount(householdId, transactionId, request.amount(), actor);
        return TransactionResponse.from(transaction, core.postings(householdId, transactionId));
    }

    @GetMapping("/{transactionId}/audit")
    public List<AuditResponse> audit(@PathVariable UUID householdId, @PathVariable UUID transactionId,
            @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        return core.audit(householdId, transactionId).stream().map(AuditResponse::from).toList();
    }

    public record TransactionRequest(@NotNull UUID accountId, @NotNull LocalDate transactionDate,
            LocalDate processedDate, @NotBlank @Size(max = 5000) String descriptionOriginal,
            @Size(max = 500) String descriptionNormalized, UUID merchantId,
            @NotNull @DecimalMin("0.0001") @Digits(integer = 15, fraction = 4) BigDecimal amount,
            @NotBlank @Pattern(regexp = "[A-Za-z]{3}") String currency,
            @NotNull TransactionType type, @NotNull TransactionStatus status, UUID categoryId,
            @NotNull TransactionSource source, @Size(max = 255) String externalId,
            @Size(max = 120) String externalIdNamespace, UUID reversalOfTransactionId,
            @NotEmpty List<@Valid PostingRequest> postings) {
        FinancialCoreService.TransactionCommand toCommand() {
            return new FinancialCoreService.TransactionCommand(accountId, transactionDate, processedDate,
                    descriptionOriginal, descriptionNormalized, merchantId, amount, currency, type, status,
                    categoryId, source, externalId, externalIdNamespace, reversalOfTransactionId,
                    postings.stream().map(p -> new FinancialCoreService.PostingCommand(p.accountId(), p.balanceDelta())).toList());
        }
    }

    public record PostingRequest(@NotNull UUID accountId, @NotNull @Digits(integer = 15, fraction = 4) BigDecimal balanceDelta) {}
    public record CategoryChangeRequest(UUID categoryId) {}
    public record MerchantChangeRequest(UUID merchantId) {}
    public record AmountChangeRequest(@NotNull @DecimalMin("0.0001") @Digits(integer = 15, fraction = 4) BigDecimal amount) {}
    public record ExpenseSummary(BigDecimal netPostedExpenses) {}
    public record PostingResponse(UUID accountId, BigDecimal balanceDelta) {
        static PostingResponse from(TransactionPosting posting) {
            return new PostingResponse(posting.getAccount().getId(), posting.getBalanceDelta());
        }
    }
    public record TransactionResponse(UUID id, UUID accountId, LocalDate transactionDate, LocalDate processedDate,
            String descriptionOriginal, String descriptionNormalized, UUID merchantId, BigDecimal amount,
            BigDecimal originalAmount, String currency,
            TransactionType type, TransactionStatus status, UUID categoryId, TransactionSource source,
            String externalId, String externalIdNamespace, UUID reversalOfTransactionId,
            List<PostingResponse> postings) {
        static TransactionResponse from(FinancialTransaction transaction, List<TransactionPosting> postings) {
            return new TransactionResponse(transaction.getId(), transaction.getAccount().getId(),
                    transaction.getTransactionDate(), transaction.getProcessedDate(), transaction.getDescriptionOriginal(),
                    transaction.getDescriptionNormalized(), transaction.getMerchant() == null ? null : transaction.getMerchant().getId(),
                    transaction.getAmount(), transaction.getOriginalAmount(), transaction.getCurrency(), transaction.getType(), transaction.getStatus(),
                    transaction.getCategory() == null ? null : transaction.getCategory().getId(), transaction.getSource(),
                    transaction.getExternalId(), transaction.getExternalIdNamespace(),
                    transaction.getReversalOf() == null ? null : transaction.getReversalOf().getId(),
                    postings.stream().map(PostingResponse::from).toList());
        }
    }
    public record AuditResponse(UUID id, String fieldName, String previousValue, String newValue,
            UUID actorUserId, Instant changedAt) {
        static AuditResponse from(TransactionChangeAudit audit) {
            return new AuditResponse(audit.getId(), audit.getFieldName(), audit.getPreviousValue(),
                    audit.getNewValue(), audit.getActor().getId(), audit.getChangedAt());
        }
    }
}
