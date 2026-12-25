package com.financialos.finance;

import com.financialos.household.Household;
import com.financialos.household.HouseholdRepository;
import com.financialos.identity.User;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FinancialCoreService {
    private final HouseholdRepository households;
    private final FinancialAccountRepository accounts;
    private final TransactionCategoryRepository categories;
    private final MerchantRepository merchants;
    private final FinancialTransactionRepository transactions;
    private final TransactionPostingRepository postings;
    private final TransactionChangeAuditRepository audits;

    public FinancialCoreService(HouseholdRepository households, FinancialAccountRepository accounts,
            TransactionCategoryRepository categories, MerchantRepository merchants,
            FinancialTransactionRepository transactions, TransactionPostingRepository postings,
            TransactionChangeAuditRepository audits) {
        this.households = households;
        this.accounts = accounts;
        this.categories = categories;
        this.merchants = merchants;
        this.transactions = transactions;
        this.postings = postings;
        this.audits = audits;
    }

    @Transactional
    public FinancialAccount createAccount(UUID householdId, FinancialAccountType type, String institutionName,
            String institutionCode, String customName, String currency, BigDecimal openingBalance,
            java.time.LocalDate openedOn) {
        Household household = household(householdId);
        String normalizedCurrency = normalizeCurrency(currency);
        return accounts.save(new FinancialAccount(household, type, cleanOptional(institutionName),
                cleanOptional(institutionCode), requiredText(customName, 120), normalizedCurrency,
                decimal(openingBalance, "openingBalance", false), openedOn));
    }

    @Transactional
    public TransactionCategory createCategory(UUID householdId, String name, CategoryKind kind) {
        Household household = household(householdId);
        String displayName = requiredText(name, 100);
        String normalized = normalizeText(displayName);
        if (categories.existsByHouseholdIdAndNormalizedName(householdId, normalized)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category already exists");
        }
        return categories.save(new TransactionCategory(household, displayName, normalized, kind));
    }

    @Transactional
    public Merchant createMerchant(UUID householdId, String name) {
        Household household = household(householdId);
        String displayName = requiredText(name, 160);
        String normalized = normalizeText(displayName);
        if (merchants.existsByHouseholdIdAndNormalizedName(householdId, normalized)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Merchant already exists");
        }
        return merchants.save(new Merchant(household, displayName, normalized));
    }

    @Transactional
    public FinancialTransaction createTransaction(UUID householdId, TransactionCommand command) {
        Household household = household(householdId);
        FinancialAccount sourceAccount = account(householdId, command.accountId());
        BigDecimal amount = decimal(command.amount(), "amount", true);
        String currency = normalizeCurrency(command.currency());
        if (!currency.equals(sourceAccount.getCurrency())) {
            throw badRequest("Transaction currency must match account currency");
        }
        if (command.externalId() != null && transactions.existsByHouseholdIdAndAccountIdAndExternalIdNamespaceAndExternalId(
                householdId, sourceAccount.getId(), command.externalIdNamespace(), command.externalId())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "External transaction id already exists for this account");
        }
        if (command.externalId() != null && cleanOptional(command.externalIdNamespace()) == null) {
            throw badRequest("An external id namespace is required when an external id is provided");
        }

        TransactionCategory category = command.categoryId() == null ? null : category(householdId, command.categoryId());
        validateCategoryKind(command.type(), category);
        Merchant merchant = command.merchantId() == null ? null : merchant(householdId, command.merchantId());
        FinancialTransaction reversalOf = command.reversalOfTransactionId() == null
                ? null : transaction(householdId, command.reversalOfTransactionId());
        if ((command.type() == TransactionType.REVERSAL || command.type() == TransactionType.REFUND) && reversalOf == null) {
            throw badRequest("A refund or reversal must reference its original transaction");
        }
        if (command.type() != TransactionType.REVERSAL && command.type() != TransactionType.REFUND && reversalOf != null) {
            throw badRequest("Only refunds and reversals can reference an original transaction");
        }
        if (command.type() == TransactionType.REFUND && reversalOf != null
                && reversalOf.getType() != TransactionType.EXPENSE && reversalOf.getType() != TransactionType.CARD_PURCHASE) {
            throw badRequest("A refund must reference an expense or card purchase");
        }
        if (command.type() == TransactionType.REFUND && reversalOf != null && amount.compareTo(reversalOf.getAmount()) > 0) {
            throw badRequest("A refund amount cannot exceed the original transaction amount");
        }
        if (command.type() == TransactionType.REVERSAL && reversalOf != null
                && (reversalOf.getStatus() != TransactionStatus.POSTED || amount.compareTo(reversalOf.getAmount()) != 0)) {
            throw badRequest("A full reversal must reference a posted transaction with the same amount");
        }

        List<ResolvedPosting> resolved = resolvePostings(householdId, sourceAccount, amount, currency, command);
        validatePostingShape(sourceAccount, amount, command.type(), resolved, reversalOf);
        FinancialTransaction transaction = transactions.save(new FinancialTransaction(household, sourceAccount,
                command.transactionDate(), command.processedDate(), requiredText(command.descriptionOriginal(), 5000),
                cleanOptional(command.descriptionNormalized()), merchant, amount, currency, command.type(),
                command.status(), category, command.source(), cleanOptional(command.externalId()),
                cleanOptional(command.externalIdNamespace()), reversalOf));
        List<TransactionPosting> transactionPostings = resolved.stream()
                .map(p -> new TransactionPosting(household, transaction, p.account(), p.balanceDelta())).toList();
        postings.saveAll(transactionPostings);
        return transaction;
    }

    @Transactional
    public FinancialTransaction changeCategory(UUID householdId, UUID transactionId, UUID categoryId, User actor) {
        FinancialTransaction transaction = transaction(householdId, transactionId);
        TransactionCategory next = categoryId == null ? null : category(householdId, categoryId);
        validateCategoryKind(transaction.getType(), next);
        UUID previousId = transaction.getCategory() == null ? null : transaction.getCategory().getId();
        UUID nextId = next == null ? null : next.getId();
        if (java.util.Objects.equals(previousId, nextId)) return transaction;
        transaction.changeCategory(next);
        audits.save(new TransactionChangeAudit(transaction.getHousehold(), transaction, actor,
                "category_id", stringify(previousId), stringify(nextId)));
        return transaction;
    }

    @Transactional
    public FinancialTransaction changeMerchant(UUID householdId, UUID transactionId, UUID merchantId, User actor) {
        FinancialTransaction transaction = transaction(householdId, transactionId);
        Merchant next = merchantId == null ? null : merchant(householdId, merchantId);
        UUID previousId = transaction.getMerchant() == null ? null : transaction.getMerchant().getId();
        UUID nextId = next == null ? null : next.getId();
        if (java.util.Objects.equals(previousId, nextId)) return transaction;
        transaction.changeMerchant(next);
        audits.save(new TransactionChangeAudit(transaction.getHousehold(), transaction, actor,
                "merchant_id", stringify(previousId), stringify(nextId)));
        return transaction;
    }

    @Transactional
    public FinancialTransaction changeAmount(UUID householdId, UUID transactionId, BigDecimal newAmount, User actor) {
        FinancialTransaction transaction = transaction(householdId, transactionId);
        BigDecimal amount = decimal(newAmount, "amount", true);
        if (transaction.getAmount().compareTo(amount) == 0) return transaction;
        BigDecimal previous = transaction.getAmount();
        List<TransactionPosting> currentPostings = postings.findAllByHouseholdIdAndTransactionId(householdId, transactionId);
        for (TransactionPosting posting : currentPostings) {
            posting.changeBalanceDelta(amount.multiply(BigDecimal.valueOf(posting.getBalanceDelta().signum())));
        }
        transaction.changeAmount(amount);
        audits.save(new TransactionChangeAudit(transaction.getHousehold(), transaction, actor,
                "amount", previous.toPlainString(), amount.toPlainString()));
        return transaction;
    }

    @Transactional
    public FinancialTransaction voidForTransferMatch(UUID householdId, UUID transactionId, User actor) {
        FinancialTransaction transaction = transaction(householdId, transactionId);
        if (transaction.getStatus() != TransactionStatus.POSTED || transaction.getType() == TransactionType.INTERNAL_TRANSFER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only posted non-transfer transactions can be replaced");
        }
        transaction.changeStatus(TransactionStatus.VOIDED);
        audits.save(new TransactionChangeAudit(transaction.getHousehold(), transaction, actor,
                "status", TransactionStatus.POSTED.name(), TransactionStatus.VOIDED.name()));
        return transaction;
    }

    @Transactional(readOnly = true)
    public List<FinancialAccount> accounts(UUID householdId) {
        return accounts.findAllByHouseholdIdOrderByCustomName(householdId);
    }

    @Transactional(readOnly = true)
    public FinancialAccount accountForHousehold(UUID householdId, UUID accountId) {
        return account(householdId, accountId);
    }

    @Transactional(readOnly = true)
    public BigDecimal calculatedBalance(FinancialAccount account) {
        BigDecimal posted = accounts.sumPostedBalanceDeltas(account.getHousehold().getId(), account.getId());
        return account.getOpeningBalance().add(posted == null ? BigDecimal.ZERO : posted);
    }

    @Transactional(readOnly = true)
    public List<TransactionCategory> categories(UUID householdId) {
        return categories.findAllByHouseholdIdOrderByName(householdId);
    }

    @Transactional(readOnly = true)
    public List<Merchant> merchants(UUID householdId) {
        return merchants.findAllByHouseholdIdOrderByName(householdId);
    }

    @Transactional(readOnly = true)
    public List<FinancialTransaction> transactions(UUID householdId) {
        return transactions.findAllByHouseholdIdOrderByTransactionDateDescCreatedAtDesc(householdId);
    }

    @Transactional(readOnly = true)
    public List<TransactionPosting> postings(UUID householdId, UUID transactionId) {
        transaction(householdId, transactionId);
        return postings.findAllByHouseholdIdAndTransactionId(householdId, transactionId);
    }

    @Transactional(readOnly = true)
    public List<TransactionChangeAudit> audit(UUID householdId, UUID transactionId) {
        transaction(householdId, transactionId);
        return audits.findAllByHouseholdIdAndTransactionIdOrderByChangedAtDesc(householdId, transactionId);
    }

    @Transactional(readOnly = true)
    public BigDecimal netPostedExpenses(UUID householdId) {
        return transactions.findAllByHouseholdIdAndStatusAndTypeIn(householdId, TransactionStatus.POSTED,
                        List.of(TransactionType.EXPENSE, TransactionType.CARD_PURCHASE,
                                TransactionType.REFUND, TransactionType.REVERSAL)).stream()
                .map(transaction -> {
                    boolean reducesExpenses = transaction.getType() == TransactionType.REFUND
                            || (transaction.getType() == TransactionType.REVERSAL
                            && transaction.getReversalOf() != null
                            && (transaction.getReversalOf().getType() == TransactionType.EXPENSE
                            || transaction.getReversalOf().getType() == TransactionType.CARD_PURCHASE));
                    return reducesExpenses ? transaction.getAmount().negate() : transaction.getAmount();
                })
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private List<ResolvedPosting> resolvePostings(UUID householdId, FinancialAccount sourceAccount,
            BigDecimal amount, String currency, TransactionCommand command) {
        List<ResolvedPosting> result = new ArrayList<>();
        for (PostingCommand posting : command.postings()) {
            FinancialAccount target = account(householdId, posting.accountId());
            if (!currency.equals(target.getCurrency())) throw badRequest("Posting account currency mismatch");
            BigDecimal delta = signedDecimal(posting.balanceDelta(), "balanceDelta");
            result.add(new ResolvedPosting(target, delta));
        }
        if (result.stream().noneMatch(p -> p.account().getId().equals(sourceAccount.getId()))) {
            throw badRequest("Postings must include the transaction source account");
        }
        if (result.stream().anyMatch(p -> p.balanceDelta().abs().compareTo(amount) != 0)) {
            throw badRequest("Each posting magnitude must equal the transaction amount");
        }
        if (result.stream().map(p -> p.account().getId()).distinct().count() != result.size()) {
            throw badRequest("A transaction may post to an account only once");
        }
        return result;
    }

    private void validatePostingShape(FinancialAccount source, BigDecimal amount, TransactionType type,
            List<ResolvedPosting> resolved, FinancialTransaction reversalOf) {
        int expected = switch (type) {
            case INTERNAL_TRANSFER, CARD_BILL_PAYMENT -> 2;
            case REVERSAL -> reversalOf == null ? 1 : (int) postings.findAllByHouseholdIdAndTransactionId(
                    reversalOf.getHousehold().getId(), reversalOf.getId()).size();
            default -> 1;
        };
        if (resolved.size() != expected) throw badRequest("Unexpected number of account postings for transaction type");
        if (type == TransactionType.CARD_PURCHASE && (source.getType() != FinancialAccountType.CREDIT_CARD
                || resolved.getFirst().balanceDelta().signum() < 0)) {
            throw badRequest("A card purchase must increase a credit card balance");
        }
        if (type == TransactionType.INTERNAL_TRANSFER) {
            if (resolved.stream().anyMatch(p -> p.account().getType() == FinancialAccountType.CREDIT_CARD)
                    || resolved.stream().map(ResolvedPosting::balanceDelta).map(BigDecimal::signum).distinct().count() != 2) {
                throw badRequest("An internal transfer requires two non-card accounts and opposite posting signs");
            }
            if (resolved.stream().filter(p -> p.account().getId().equals(source.getId()))
                    .anyMatch(p -> p.balanceDelta().signum() >= 0)) {
                throw badRequest("The source account posting for a transfer must reduce its balance");
            }
        }
        if (type == TransactionType.CARD_BILL_PAYMENT) {
            long cards = resolved.stream().filter(p -> p.account().getType() == FinancialAccountType.CREDIT_CARD).count();
            if (cards != 1 || source.getType() == FinancialAccountType.CREDIT_CARD
                    || resolved.stream().anyMatch(p -> p.balanceDelta().signum() >= 0)) {
                throw badRequest("A card payment must reduce one card liability and one non-card balance");
            }
        }
        if (type == TransactionType.INCOME && resolved.getFirst().balanceDelta().signum() < 0) {
            throw badRequest("Income must increase an asset account balance");
        }
        if (type == TransactionType.INCOME && source.getType() == FinancialAccountType.CREDIT_CARD) {
            throw badRequest("Income cannot be posted to a credit card account");
        }
        if ((type == TransactionType.EXPENSE || type == TransactionType.FEE || type == TransactionType.CASH_WITHDRAWAL)
                && resolved.getFirst().balanceDelta().signum() > 0) {
            throw badRequest("This transaction type must reduce the source account balance");
        }
        if ((type == TransactionType.EXPENSE || type == TransactionType.FEE || type == TransactionType.CASH_WITHDRAWAL)
                && source.getType() == FinancialAccountType.CREDIT_CARD) {
            throw badRequest("Use CARD_PURCHASE for expenses on a credit card account");
        }
        if (type == TransactionType.CASH_DEPOSIT && resolved.getFirst().balanceDelta().signum() < 0) {
            throw badRequest("A cash deposit must increase the source account balance");
        }
        if (type == TransactionType.REFUND) {
            int expectedSign = source.getType() == FinancialAccountType.CREDIT_CARD ? -1 : 1;
            if (resolved.getFirst().balanceDelta().signum() != expectedSign) {
                throw badRequest("Refund posting sign does not match the destination account");
            }
        }
        if (type == TransactionType.REVERSAL && reversalOf != null) {
            List<TransactionPosting> original = postings.findAllByHouseholdIdAndTransactionId(
                    reversalOf.getHousehold().getId(), reversalOf.getId());
            for (TransactionPosting originalPosting : original) {
                boolean inverseExists = resolved.stream().anyMatch(p -> p.account().getId().equals(originalPosting.getAccount().getId())
                        && p.balanceDelta().compareTo(originalPosting.getBalanceDelta().negate()) == 0);
                if (!inverseExists) throw badRequest("A reversal must invert every original account posting");
            }
        }
    }

    private void validateCategoryKind(TransactionType type, TransactionCategory category) {
        if (category == null) return;
        CategoryKind expected = switch (type) {
            case INCOME -> CategoryKind.INCOME;
            case EXPENSE, CARD_PURCHASE, REFUND, REVERSAL, FEE -> CategoryKind.EXPENSE;
            default -> throw badRequest("Transfers and settlements cannot have an income or expense category");
        };
        if (category.getKind() != expected) throw badRequest("Category kind does not match transaction type");
    }

    private Household household(UUID id) {
        return households.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private FinancialAccount account(UUID householdId, UUID id) {
        return accounts.findByHouseholdIdAndId(householdId, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private TransactionCategory category(UUID householdId, UUID id) {
        return categories.findByHouseholdIdAndId(householdId, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private Merchant merchant(UUID householdId, UUID id) {
        return merchants.findByHouseholdIdAndId(householdId, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private FinancialTransaction transaction(UUID householdId, UUID id) {
        return transactions.findByHouseholdIdAndId(householdId, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private String normalizeCurrency(String currency) {
        String normalized = requiredText(currency, 3).toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z]{3}")) throw badRequest("Currency must be a three-letter code");
        return normalized;
    }
    private BigDecimal decimal(BigDecimal value, String field, boolean positive) {
        if (value == null || (positive && value.signum() <= 0) || value.scale() > 4
                || (long) value.precision() - value.scale() > 15) {
            throw badRequest(field + " must fit NUMERIC(19,4)" + (positive ? " and be positive" : ""));
        }
        return value;
    }
    private BigDecimal signedDecimal(BigDecimal value, String field) {
        if (value == null || value.signum() == 0 || value.scale() > 4
                || (long) value.precision() - value.scale() > 15) {
            throw badRequest(field + " must be non-zero and fit NUMERIC(19,4)");
        }
        return value;
    }
    private String requiredText(String value, int max) {
        if (value == null || value.trim().isEmpty() || value.trim().length() > max) throw badRequest("Invalid text field");
        return value.trim();
    }
    private String cleanOptional(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
    private String normalizeText(String value) {
        String decomposed = Normalizer.normalize(value, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return decomposed.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll(" +", " ");
    }
    private String stringify(UUID value) { return value == null ? null : value.toString(); }
    private ResponseStatusException badRequest(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST, message); }

    public record TransactionCommand(UUID accountId, java.time.LocalDate transactionDate,
            java.time.LocalDate processedDate, String descriptionOriginal, String descriptionNormalized,
            UUID merchantId, BigDecimal amount, String currency, TransactionType type, TransactionStatus status,
            UUID categoryId, TransactionSource source, String externalId, String externalIdNamespace,
            UUID reversalOfTransactionId, List<PostingCommand> postings) {}
    public record PostingCommand(UUID accountId, BigDecimal balanceDelta) {}
    private record ResolvedPosting(FinancialAccount account, BigDecimal balanceDelta) {}
}
