package com.financialos.importing;

import com.financialos.finance.FinancialAccount;
import com.financialos.finance.FinancialAccountRepository;
import com.financialos.finance.FinancialAccountStatus;
import com.financialos.finance.FinancialAccountType;
import com.financialos.finance.FinancialCoreService;
import com.financialos.finance.FinancialSnapshotService;
import com.financialos.finance.FinancialTransaction;
import com.financialos.finance.FinancialTransactionRepository;
import com.financialos.finance.TransactionSource;
import com.financialos.finance.TransactionStatus;
import com.financialos.finance.TransactionType;
import com.financialos.household.Household;
import com.financialos.household.HouseholdRepository;
import com.financialos.identity.User;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class OfxImportService {
    private static final String PARSER_VERSION = "ofx-v1";
    private static final String OFX_FITID_NAMESPACE = "OFX_FITID";
    private final OfxStatementParser parser;
    private final ImportBatchRepository batches;
    private final ImportRecordRepository records;
    private final FinancialAccountRepository accounts;
    private final FinancialTransactionRepository transactions;
    private final HouseholdRepository households;
    private final FinancialCoreService core;
    private final FinancialSnapshotService snapshots;

    public OfxImportService(OfxStatementParser parser, ImportBatchRepository batches,
            ImportRecordRepository records, FinancialAccountRepository accounts,
            FinancialTransactionRepository transactions, HouseholdRepository households,
            FinancialCoreService core, FinancialSnapshotService snapshots) {
        this.parser = parser; this.batches = batches; this.records = records; this.accounts = accounts;
        this.transactions = transactions; this.households = households; this.core = core; this.snapshots = snapshots;
    }

    @Transactional
    public ImportBatch preview(UUID householdId, User actor, UUID accountId, String fileName, byte[] bytes) {
        FinancialAccount account = accounts.findByHouseholdIdAndId(householdId, accountId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (account.getStatus() != FinancialAccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only active accounts can receive imports");
        }
        Household household = households.findById(householdId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        ImportBatch batch = batches.save(new ImportBatch(household, account, null, actor,
                safeFileName(fileName), sha256(bytes), PARSER_VERSION, ImportFormat.OFX, null, null));
        final OfxStatementParser.ParsedStatement statement;
        try {
            statement = parser.parse(bytes);
        } catch (IllegalArgumentException exception) {
            records.save(invalidRecord(household, batch, 1, "", Map.of(), "OFX_FILE_INVALID", safeError(exception.getMessage())));
            batch.previewFinished(0, 0, 1, true);
            return batch;
        }
        if (statement.currency() != null && !account.getCurrency().equals(statement.currency())) {
            records.save(invalidRecord(household, batch, 1, "", Map.of("CURDEF", statement.currency()),
                    "CURRENCY_MISMATCH", "OFX currency does not match the selected financial account"));
            batch.previewFinished(0, 0, 1, true);
            return batch;
        }
        batch.captureSnapshotBalance(statement.snapshotBalance(), statement.snapshotObservedAt());

        int duplicateCount = 0;
        int invalidCount = 0;
        Map<String, ImportRecord> seenIds = new LinkedHashMap<>();
        Map<String, ImportRecord> seenFingerprints = new LinkedHashMap<>();
        int rowNumber = 1;
        for (OfxStatementParser.OfxTransaction source : statement.transactions()) {
            ImportRecord record;
            if (!source.valid()) {
                record = invalidRecord(household, batch, rowNumber, source.raw(), source.fields(),
                        source.errorCode(), safeError(source.errorMessage()));
            } else {
                try {
                    record = classify(householdId, household, account, batch, rowNumber, source, seenIds, seenFingerprints);
                } catch (RowValidationException error) {
                    record = invalidRecord(household, batch, rowNumber, source.raw(), source.fields(),
                            error.code, error.getMessage());
                }
            }
            records.save(record);
            if (record.getStatus() == ImportRecordStatus.INVALID) invalidCount++;
            if (record.getStatus() == ImportRecordStatus.DUPLICATE
                    || record.getStatus() == ImportRecordStatus.POSSIBLE_DUPLICATE) duplicateCount++;
            if (record.getExternalId() != null) seenIds.putIfAbsent(record.getExternalId(), record);
            if (record.getRowFingerprint() != null) seenFingerprints.putIfAbsent(record.getRowFingerprint(), record);
            rowNumber++;
        }
        batch.previewFinished(statement.transactions().size(), duplicateCount, invalidCount, false);
        return batch;
    }

    @Transactional
    public ImportBatch confirm(UUID householdId, UUID batchId, Set<UUID> includePossibleDuplicateIds) {
        ImportBatch batch = batches.findByHouseholdIdAndIdForUpdate(householdId, batchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (batch.getFormat() != ImportFormat.OFX) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        if (batch.getStatus() == ImportBatchStatus.CONFIRMED || batch.getStatus() == ImportBatchStatus.PARTIAL) return batch;
        if (batch.getStatus() != ImportBatchStatus.PREVIEWED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a previewed import can be confirmed");
        }
        accounts.findByHouseholdIdAndIdForUpdate(householdId, batch.getAccount().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Set<UUID> include = includePossibleDuplicateIds == null ? Set.of() : Set.copyOf(includePossibleDuplicateIds);
        List<ImportRecord> all = records.findAllByHouseholdIdAndBatchIdOrderByRowNumber(householdId, batchId);
        Set<UUID> possibleIds = all.stream().filter(r -> r.getStatus() == ImportRecordStatus.POSSIBLE_DUPLICATE)
                .map(ImportRecord::getId).collect(java.util.stream.Collectors.toSet());
        if (!possibleIds.containsAll(include)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Duplicate selection must refer to this preview");
        }
        int imported = 0; int duplicates = 0; int invalid = 0;
        for (ImportRecord record : all) {
            if (record.getStatus() == ImportRecordStatus.INVALID) { invalid++; continue; }
            if (record.getStatus() == ImportRecordStatus.DUPLICATE) { duplicates++; continue; }
            if (record.getStatus() == ImportRecordStatus.POSSIBLE_DUPLICATE && !include.contains(record.getId())) {
                record.markDuplicate(record.getDuplicateCandidate()); duplicates++; continue;
            }
            ImportRecord sameFile = records.findPriorSameFileRecords(householdId, batch.getAccount().getId(),
                    batchId, batch.getFileSha256(), record.getRowNumber()).stream().findFirst().orElse(null);
            if (sameFile != null) {
                FinancialTransaction tx = sameFile.getTransaction() != null ? sameFile.getTransaction() : sameFile.getDuplicateCandidate();
                record.markDuplicate(tx); duplicates++; continue;
            }
            List<FinancialTransaction> externalCandidates = record.getExternalId() == null ? List.of()
                    : transactions.findAllByHouseholdIdAndAccountIdAndExternalId(householdId,
                            batch.getAccount().getId(), record.getExternalId());
            FinancialTransaction existingId = externalCandidates.stream().filter(item -> matches(record, item)).findFirst().orElse(null);
            if (existingId != null) {
                record.markDuplicate(existingId); duplicates++;
                continue;
            }
            if (!externalCandidates.isEmpty()) {
                record.markInvalid("EXTERNAL_ID_CONFLICT", "OFX FITID exists with different transaction data"); invalid++;
                continue;
            }
            FinancialTransaction matching = findExactTransaction(householdId, batch.getAccount(), record);
            if (matching != null) { record.markDuplicate(matching); duplicates++; continue; }
            record.markImported(createTransaction(batch, record)); imported++;
        }
        snapshots.createFromImport(batch);
        batch.confirmFinished(imported, duplicates, invalid);
        return batch;
    }

    private ImportRecord classify(UUID householdId, Household household, FinancialAccount account, ImportBatch batch,
            int rowNumber, OfxStatementParser.OfxTransaction source, Map<String, ImportRecord> seenIds,
            Map<String, ImportRecord> seenFingerprints) {
        if (source.fitId() != null && source.fitId().length() > 255) {
            throw rowError("EXTERNAL_ID_TOO_LONG", "OFX FITID exceeds 255 characters");
        }
        TransactionType type;
        boolean outflow = source.signedAmount().signum() < 0;
        if (account.getType() == FinancialAccountType.CREDIT_CARD) {
            if (!outflow) throw rowError("CARD_CREDIT_REQUIRES_REVIEW", "Credit card credits require a purchase link for refund accounting");
            type = TransactionType.CARD_PURCHASE;
        } else {
            type = outflow ? TransactionType.EXPENSE : TransactionType.INCOME;
        }
        BigDecimal amount = source.signedAmount().abs();
        String description = source.description();
        String normalized = normalize(description);
        String fingerprint = sha256(account.getId() + "|" + source.date() + "|" + amount.toPlainString()
                + "|" + account.getCurrency() + "|" + normalized + "|" + type);
        Map<String, String> interpreted = new LinkedHashMap<>();
        interpreted.put("transactionDate", source.date().toString());
        if (source.processedDate() != null) interpreted.put("processedDate", source.processedDate().toString());
        interpreted.put("description", description); interpreted.put("normalizedDescription", normalized);
        interpreted.put("signedAmount", source.signedAmount().toPlainString());
        interpreted.put("amount", amount.toPlainString()); interpreted.put("currency", account.getCurrency());
        interpreted.put("type", type.name()); interpreted.put("externalId", source.fitId() == null ? "" : source.fitId());
        ImportRecord duplicate = null;
        String errorCode = null; String errorMessage = null;
        if (source.fitId() != null) {
            duplicate = records.findPriorSameFileRecords(householdId, account.getId(), batch.getId(),
                    batch.getFileSha256(), rowNumber).stream().findFirst().orElse(null);
            if (duplicate == null) {
                List<FinancialTransaction> candidates = transactions.findAllByHouseholdIdAndAccountIdAndExternalId(
                        householdId, account.getId(), source.fitId());
                FinancialTransaction byId = candidates.stream().filter(tx -> matches(source.date(), amount, account.getCurrency(), type, normalized, tx)).findFirst().orElse(null);
                if (byId != null) {
                    return new ImportRecord(household, batch, rowNumber, source.raw(), source.fields(), interpreted,
                                fingerprint, ImportRecordStatus.DUPLICATE, source.date(), source.processedDate(), description,
                                amount, account.getCurrency(), type.name(), source.fitId(), byId, "EXTERNAL_ID_EXISTS",
                                "External transaction id already exists for this account");
                }
                if (!candidates.isEmpty()) {
                    return invalidRecord(household, batch, rowNumber, source.raw(), source.fields(),
                            "EXTERNAL_ID_CONFLICT", "OFX FITID exists with different transaction data");
                }
            }
            ImportRecord inFile = seenIds.get(source.fitId());
            if (inFile != null) return new ImportRecord(household, batch, rowNumber, source.raw(), source.fields(), interpreted,
                    fingerprint, ImportRecordStatus.POSSIBLE_DUPLICATE, source.date(), source.processedDate(), description,
                    amount, account.getCurrency(), type.name(), source.fitId(), inFile.getTransaction(),
                    "POSSIBLE_DUPLICATE_EXTERNAL_ID", "FITID repeats within this statement");
        }
        ImportRecord sameSignature = seenFingerprints.get(fingerprint);
        if (sameSignature != null) return new ImportRecord(household, batch, rowNumber, source.raw(), source.fields(), interpreted,
                fingerprint, ImportRecordStatus.POSSIBLE_DUPLICATE, source.date(), source.processedDate(), description,
                amount, account.getCurrency(), type.name(), source.fitId(), sameSignature.getTransaction(),
                "POSSIBLE_DUPLICATE_IN_FILE", "This row resembles an earlier row in this statement");
        FinancialTransaction exact = transactions.findAllByHouseholdIdAndAccountIdAndTransactionDateAndAmountAndCurrencyAndType(
                        householdId, account.getId(), source.date(), amount, account.getCurrency(), type).stream()
                .filter(tx -> normalized.equals(tx.getDescriptionNormalized())).findFirst().orElse(null);
        if (exact != null) return new ImportRecord(household, batch, rowNumber, source.raw(), source.fields(), interpreted,
                fingerprint, ImportRecordStatus.POSSIBLE_DUPLICATE, source.date(), source.processedDate(), description,
                amount, account.getCurrency(), type.name(), source.fitId(), exact, "POSSIBLE_DUPLICATE",
                "A matching date, amount and description already exist across import sources");
        return new ImportRecord(household, batch, rowNumber, source.raw(), source.fields(), interpreted, fingerprint,
                ImportRecordStatus.READY, source.date(), source.processedDate(), description, amount,
                account.getCurrency(), type.name(), source.fitId(), null, errorCode, errorMessage);
    }

    private FinancialTransaction createTransaction(ImportBatch batch, ImportRecord record) {
        TransactionType type = TransactionType.valueOf(record.getTransactionType());
        BigDecimal delta = type == TransactionType.CARD_PURCHASE ? record.getAmount()
                : type == TransactionType.EXPENSE ? record.getAmount().negate() : record.getAmount();
        return core.createTransaction(batch.getHousehold().getId(), new FinancialCoreService.TransactionCommand(
                batch.getAccount().getId(), record.getTransactionDate(), record.getProcessedDate(),
                record.getDescriptionOriginal(), record.getInterpretedFields().get("normalizedDescription"), null,
                record.getAmount(), record.getCurrency(), type, TransactionStatus.POSTED, null,
                TransactionSource.OFX, record.getExternalId(), record.getExternalId() == null ? null : OFX_FITID_NAMESPACE,
                null, List.of(new FinancialCoreService.PostingCommand(batch.getAccount().getId(), delta))));
    }

    private FinancialTransaction findExactTransaction(UUID householdId, FinancialAccount account, ImportRecord r) {
        return transactions.findAllByHouseholdIdAndAccountIdAndTransactionDateAndAmountAndCurrencyAndType(householdId,
                        account.getId(), r.getTransactionDate(), r.getAmount(), r.getCurrency(), TransactionType.valueOf(r.getTransactionType()))
                .stream().filter(tx -> normalize(r.getDescriptionOriginal()).equals(tx.getDescriptionNormalized())).findFirst().orElse(null);
    }
    private boolean matches(ImportRecord record, FinancialTransaction tx) {
        return matches(record.getTransactionDate(), record.getAmount(), record.getCurrency(),
                TransactionType.valueOf(record.getTransactionType()), normalize(record.getDescriptionOriginal()), tx);
    }
    private boolean matches(java.time.LocalDate date, BigDecimal amount, String currency, TransactionType type,
            String description, FinancialTransaction tx) {
        return date.equals(tx.getTransactionDate()) && amount.compareTo(tx.getAmount()) == 0
                && currency.equals(tx.getCurrency()) && type == tx.getType()
                && description.equals(tx.getDescriptionNormalized());
    }
    private ImportRecord invalidRecord(Household household, ImportBatch batch, int row, String raw,
            Map<String, String> fields, String code, String message) {
        return new ImportRecord(household, batch, row, raw, fields, Map.of(), null, ImportRecordStatus.INVALID,
                null, null, null, null, null, null, null, null, code, message);
    }
    private String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll(" +", " ");
    }
    private String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (Exception e) { throw new IllegalStateException("SHA-256 unavailable", e); }
    }
    private String sha256(String text) { return sha256(text.getBytes(StandardCharsets.UTF_8)); }
    private String safeFileName(String filename) {
        if (filename == null || filename.isBlank()) return "statement.ofx";
        String safe = filename.replace('\\', '/'); safe = safe.substring(safe.lastIndexOf('/') + 1)
                .replaceAll("[\\r\\n\\p{Cntrl}]", "_").trim();
        return safe.isBlank() ? "statement.ofx" : safe.substring(0, Math.min(255, safe.length()));
    }
    private String safeError(String message) { return message == null || message.isBlank() ? "OFX record is invalid" : message.substring(0, Math.min(500, message.length())); }
    private RowValidationException rowError(String code, String message) { return new RowValidationException(code, message); }
    private static final class RowValidationException extends RuntimeException {
        private final String code;
        private RowValidationException(String code, String message) { super(message); this.code = code; }
    }
}
