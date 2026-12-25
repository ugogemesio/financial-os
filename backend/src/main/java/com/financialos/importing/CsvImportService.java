package com.financialos.importing;

import com.financialos.finance.FinancialAccount;
import com.financialos.finance.FinancialAccountRepository;
import com.financialos.finance.FinancialAccountStatus;
import com.financialos.finance.FinancialAccountType;
import com.financialos.finance.FinancialCoreService;
import com.financialos.finance.FinancialTransaction;
import com.financialos.finance.FinancialTransactionRepository;
import com.financialos.finance.TransactionSource;
import com.financialos.finance.TransactionStatus;
import com.financialos.finance.TransactionType;
import com.financialos.household.Household;
import com.financialos.household.HouseholdRepository;
import com.financialos.identity.User;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.time.chrono.IsoEra;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CsvImportService {
    private static final String PARSER_VERSION = "csv-v1";
    private static final String CSV_EXTERNAL_NAMESPACE = "CSV";
    private static final int MAX_COLUMNS = 100;
    private static final int MAX_CELL_CHARS = 20_000;

    private final ImportBatchRepository batches;
    private final ImportRecordRepository records;
    private final ImportProfileService profileService;
    private final FinancialAccountRepository accounts;
    private final FinancialTransactionRepository transactions;
    private final HouseholdRepository households;
    private final FinancialCoreService financialCore;
    private final int maximumRows;

    public CsvImportService(ImportBatchRepository batches, ImportRecordRepository records,
            ImportProfileService profileService, FinancialAccountRepository accounts,
            FinancialTransactionRepository transactions, HouseholdRepository households,
            FinancialCoreService financialCore,
            @Value("${app.import.csv.max-rows:10000}") int maximumRows) {
        this.batches = batches;
        this.records = records;
        this.profileService = profileService;
        this.accounts = accounts;
        this.transactions = transactions;
        this.households = households;
        this.financialCore = financialCore;
        this.maximumRows = maximumRows;
    }

    @Transactional
    public ImportBatch preview(UUID householdId, User actor, UUID accountId, UUID profileId,
            String originalFileName, byte[] fileContent) {
        FinancialAccount account = accounts.findByHouseholdIdAndId(householdId, accountId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (account.getStatus() != FinancialAccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only active accounts can receive imports");
        }
        ImportProfile profile = profileService.require(householdId, profileId);
        if (profile.getAccount() != null && !profile.getAccount().getId().equals(accountId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Import profile is bound to another account");
        }
        Household household = households.findById(householdId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String hash = sha256(fileContent);
        ImportBatch batch = batches.save(new ImportBatch(household, account, profile, actor,
                safeFileName(originalFileName), hash, PARSER_VERSION));

        if (fileContent.length == 0) {
            records.save(invalidRecord(household, batch, 1, "", Map.of(), "EMPTY_FILE", "The uploaded CSV file is empty"));
            batch.previewFinished(0, 0, 1, true);
            return batch;
        }

        final String content;
        try {
            content = decodeUtf8(fileContent);
        } catch (CharacterCodingException exception) {
            records.save(invalidRecord(household, batch, 1, "", Map.of(), "INVALID_ENCODING", "File must be valid UTF-8 text"));
            batch.previewFinished(0, 0, 1, true);
            return batch;
        }
        if (content.indexOf('\0') >= 0) {
            records.save(invalidRecord(household, batch, 1, "", Map.of(), "INVALID_CONTENT", "CSV contains a binary control character"));
            batch.previewFinished(0, 0, 1, true);
            return batch;
        }

        String csvContent = content.startsWith("\uFEFF") ? content.substring(1) : content;
        PreviewCounts counts = new PreviewCounts();
        Map<String, ImportRecord> seenFingerprints = new LinkedHashMap<>();
        Map<String, ImportRecord> seenExternalIds = new LinkedHashMap<>();
        try (CSVParser parser = csvFormat(profile).parse(new StringReader(csvContent))) {
            List<String> headers = parser.getHeaderNames();
            validateHeaders(headers, profile);
            for (CSVRecord csvRecord : parser) {
                int rowNumber = Math.toIntExact(csvRecord.getRecordNumber() + 1);
                if (counts.totalRows >= maximumRows) {
                    records.save(invalidRecord(household, batch, rowNumber, "", Map.of(),
                            "ROW_LIMIT_EXCEEDED", "CSV exceeds the configured row limit"));
                    counts.totalRows++;
                    counts.invalidRows++;
                    counts.failed = true;
                    break;
                }
                counts.totalRows++;
                RawCsvRow raw = null;
                try {
                    raw = rawRow(csvRecord, headers, profile.getDelimiter());
                    if (csvRecord.size() != headers.size() || raw.fields().size() != headers.size()) {
                        records.save(invalidRecord(household, batch, rowNumber, raw.serialized(), raw.fields(),
                                "COLUMN_COUNT_MISMATCH", "Row has a different number of columns than the header"));
                        counts.invalidRows++;
                        continue;
                    }
                    if (raw.fields().values().stream().anyMatch(value -> value.length() > MAX_CELL_CHARS)) {
                        records.save(invalidRecord(household, batch, rowNumber, raw.serialized(), raw.fields(),
                                "CELL_TOO_LONG", "CSV cell exceeds the maximum length"));
                        counts.invalidRows++;
                        continue;
                    }
                    ParsedRow parsed = parseRow(profile, account, raw.fields());
                    ImportRecord record = classifyRow(householdId, household, account, profile, batch,
                            rowNumber, raw, parsed, seenFingerprints, seenExternalIds);
                    records.save(record);
                    if (record.getStatus() == ImportRecordStatus.INVALID) counts.invalidRows++;
                    if (record.getStatus() == ImportRecordStatus.DUPLICATE
                            || record.getStatus() == ImportRecordStatus.POSSIBLE_DUPLICATE) counts.duplicateRows++;
                    if (parsed.fingerprint() != null) seenFingerprints.putIfAbsent(parsed.fingerprint(), record);
                    if (parsed.externalId() != null) seenExternalIds.putIfAbsent(parsed.externalId(), record);
                } catch (RowValidationException exception) {
                    records.save(invalidRecord(household, batch, rowNumber, raw == null ? "" : raw.serialized(),
                            raw == null ? Map.of() : raw.fields(),
                            exception.code(), exception.getMessage()));
                    counts.invalidRows++;
                }
            }
        } catch (IOException | IllegalArgumentException | RowValidationException exception) {
            int rowNumber = counts.totalRows + 2;
            records.save(invalidRecord(household, batch, rowNumber, "", Map.of(),
                    "CSV_PARSE_ERROR", "CSV structure could not be parsed"));
            counts.totalRows++;
            counts.invalidRows++;
            counts.failed = true;
        }
        batch.previewFinished(counts.totalRows, counts.duplicateRows, counts.invalidRows, counts.failed);
        return batch;
    }

    @Transactional
    public ImportBatch confirm(UUID householdId, UUID batchId, Set<UUID> includePossibleDuplicateIds) {
        ImportBatch batch = requireBatchForUpdate(householdId, batchId);
        if (batch.getStatus() == ImportBatchStatus.CONFIRMED || batch.getStatus() == ImportBatchStatus.PARTIAL) return batch;
        if (batch.getStatus() != ImportBatchStatus.PREVIEWED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a previewed import can be confirmed");
        }
        // Serialize confirmations against the same account, then repeat the uniqueness check under the lock.
        accounts.findByHouseholdIdAndIdForUpdate(householdId, batch.getAccount().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Set<UUID> include = includePossibleDuplicateIds == null ? Set.of() : Set.copyOf(includePossibleDuplicateIds);
        List<ImportRecord> batchRecords = records.findAllByHouseholdIdAndBatchIdOrderByRowNumber(householdId, batchId);
        Set<UUID> previewedPossibleIds = batchRecords.stream()
                .filter(record -> record.getStatus() == ImportRecordStatus.POSSIBLE_DUPLICATE)
                .map(ImportRecord::getId).collect(java.util.stream.Collectors.toSet());
        if (!previewedPossibleIds.containsAll(include)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Possible duplicate selection must refer to this preview");
        }

        int imported = 0;
        int duplicates = 0;
        int invalid = 0;
        for (ImportRecord record : batchRecords) {
            if (record.getStatus() == ImportRecordStatus.INVALID) {
                invalid++;
                continue;
            }
            if (record.getStatus() == ImportRecordStatus.DUPLICATE) {
                duplicates++;
                continue;
            }
            if (record.getStatus() == ImportRecordStatus.POSSIBLE_DUPLICATE && !include.contains(record.getId())) {
                record.markDuplicate(record.getDuplicateCandidate());
                duplicates++;
                continue;
            }
            ImportRecord sameFileAlreadyConfirmed = records.findPriorSameFileRecords(householdId,
                    batch.getAccount().getId(), batchId, batch.getFileSha256(), record.getRowNumber())
                    .stream().findFirst().orElse(null);
            if (sameFileAlreadyConfirmed != null) {
                FinancialTransaction prior = sameFileAlreadyConfirmed.getTransaction() != null
                        ? sameFileAlreadyConfirmed.getTransaction() : sameFileAlreadyConfirmed.getDuplicateCandidate();
                record.markDuplicate(prior);
                duplicates++;
                continue;
            }
            List<FinancialTransaction> externalCandidates = record.getExternalId() == null ? List.of()
                    : transactions.findAllByHouseholdIdAndAccountIdAndExternalId(
                            householdId, batch.getAccount().getId(), record.getExternalId());
            FinancialTransaction existingExternal = externalCandidates.stream().filter(item -> matches(record, item)).findFirst().orElse(null);
            if (existingExternal != null) {
                    record.markDuplicate(existingExternal);
                    duplicates++;
                continue;
            }
            if (!externalCandidates.isEmpty()) {
                record.markInvalid("EXTERNAL_ID_CONFLICT", "External id already exists with different transaction data");
                invalid++;
                continue;
            }
            if (record.getStatus() == ImportRecordStatus.READY) {
                FinancialTransaction possibleExisting = transactions
                        .findAllByHouseholdIdAndAccountIdAndTransactionDateAndAmountAndCurrencyAndType(
                                householdId, batch.getAccount().getId(), record.getTransactionDate(),
                                record.getAmount(), record.getCurrency(), typeOf(record))
                        .stream().filter(item -> normalizeDescription(record.getDescriptionOriginal())
                                .equals(item.getDescriptionNormalized())).findFirst().orElse(null);
                if (possibleExisting != null) {
                    record.markDuplicate(possibleExisting);
                    duplicates++;
                    continue;
                }
            }
            FinancialTransaction transaction = createFinancialTransaction(batch, record);
            record.markImported(transaction);
            imported++;
        }
        batch.confirmFinished(imported, duplicates, invalid);
        return batch;
    }

    @Transactional
    public ImportBatch cancel(UUID householdId, UUID batchId) {
        ImportBatch batch = requireBatchForUpdate(householdId, batchId);
        if (batch.getStatus() == ImportBatchStatus.CANCELLED) return batch;
        if (batch.getStatus() != ImportBatchStatus.PREVIEWED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a previewed import can be cancelled");
        }
        batch.cancel();
        return batch;
    }

    @Transactional(readOnly = true)
    public ImportBatch get(UUID householdId, UUID batchId) { return requireBatch(householdId, batchId); }

    @Transactional(readOnly = true)
    public List<ImportRecord> sample(UUID householdId, UUID batchId) {
        requireBatch(householdId, batchId);
        return records.findTop100ByHouseholdIdAndBatchIdOrderByRowNumber(householdId, batchId);
    }

    @Transactional(readOnly = true)
    public List<ImportRecord> allRecords(UUID householdId, UUID batchId) {
        requireBatch(householdId, batchId);
        return records.findAllByHouseholdIdAndBatchIdOrderByRowNumber(householdId, batchId);
    }

    private ImportBatch requireBatch(UUID householdId, UUID batchId) {
        return batches.findByHouseholdIdAndId(householdId, batchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private ImportBatch requireBatchForUpdate(UUID householdId, UUID batchId) {
        return batches.findByHouseholdIdAndIdForUpdate(householdId, batchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private FinancialTransaction createFinancialTransaction(ImportBatch batch, ImportRecord record) {
        TransactionType type = typeOf(record);
        BigDecimal postingDelta = type == TransactionType.CARD_PURCHASE
                ? record.getAmount() : type == TransactionType.EXPENSE ? record.getAmount().negate() : record.getAmount();
        return financialCore.createTransaction(batch.getHousehold().getId(), new FinancialCoreService.TransactionCommand(
                batch.getAccount().getId(), record.getTransactionDate(), record.getProcessedDate(),
                record.getDescriptionOriginal(), record.getInterpretedFields().get("normalizedDescription"),
                null, record.getAmount(), record.getCurrency(), type, TransactionStatus.POSTED,
                null, TransactionSource.CSV, record.getExternalId(),
                record.getExternalId() == null ? null : CSV_EXTERNAL_NAMESPACE, null,
                List.of(new FinancialCoreService.PostingCommand(batch.getAccount().getId(), postingDelta))));
    }

    private TransactionType typeOf(ImportRecord record) {
        return TransactionType.valueOf(record.getTransactionType());
    }

    private ImportRecord classifyRow(UUID householdId, Household household, FinancialAccount account,
            ImportProfile profile, ImportBatch batch, int rowNumber, RawCsvRow raw, ParsedRow parsed,
            Map<String, ImportRecord> seenFingerprints, Map<String, ImportRecord> seenExternalIds) {
        ImportRecord sameFileRecord = records.findPriorSameFileRecords(householdId, account.getId(), batch.getId(),
                batch.getFileSha256(), rowNumber).stream().findFirst().orElse(null);
        if (sameFileRecord != null) {
            FinancialTransaction existing = sameFileRecord.getTransaction() != null
                    ? sameFileRecord.getTransaction() : sameFileRecord.getDuplicateCandidate();
            return record(household, batch, rowNumber, raw, parsed, ImportRecordStatus.DUPLICATE,
                    existing, "FILE_ALREADY_SEEN", "This file row exists in another import attempt");
        }
        if (parsed.externalId() != null) {
            ImportRecord priorInFile = seenExternalIds.get(parsed.externalId());
            if (priorInFile != null) {
                if (!matches(parsed, priorInFile)) {
                    return record(household, batch, rowNumber, raw, parsed, ImportRecordStatus.INVALID,
                            null, "EXTERNAL_ID_CONFLICT", "The same external id has different row data in this file");
                }
                return record(household, batch, rowNumber, raw, parsed, ImportRecordStatus.POSSIBLE_DUPLICATE,
                        priorInFile.getTransaction(), "POSSIBLE_DUPLICATE_EXTERNAL_ID", "External id repeats within this file");
            }
        }
        if (parsed.externalId() != null) {
            List<FinancialTransaction> externalCandidates = transactions
                    .findAllByHouseholdIdAndAccountIdAndExternalId(householdId, account.getId(), parsed.externalId());
            FinancialTransaction sameExternalId = externalCandidates.stream().filter(item -> matches(parsed, item)).findFirst().orElse(null);
            if (sameExternalId != null) {
                return record(household, batch, rowNumber, raw, parsed, ImportRecordStatus.DUPLICATE,
                        sameExternalId, "EXTERNAL_ID_EXISTS", "External transaction id already exists for this account");
            }
            if (!externalCandidates.isEmpty()) {
                return record(household, batch, rowNumber, raw, parsed, ImportRecordStatus.INVALID,
                        null, "EXTERNAL_ID_CONFLICT", "External id already exists with different transaction data");
            }
        }
        ImportRecord previousInBatch = seenFingerprints.get(parsed.fingerprint());
        if (previousInBatch != null) {
            return record(household, batch, rowNumber, raw, parsed, ImportRecordStatus.POSSIBLE_DUPLICATE,
                    previousInBatch.getTransaction() != null ? previousInBatch.getTransaction() : previousInBatch.getDuplicateCandidate(),
                    "POSSIBLE_DUPLICATE_IN_FILE", "This row resembles an earlier row in the same file");
        }
        FinancialTransaction possibleExisting = transactions
                .findAllByHouseholdIdAndAccountIdAndTransactionDateAndAmountAndCurrencyAndType(householdId,
                        account.getId(), parsed.transactionDate(), parsed.amount(), account.getCurrency(), parsed.type())
                .stream().filter(item -> parsed.normalizedDescription().equals(item.getDescriptionNormalized()))
                .findFirst().orElse(null);
        if (possibleExisting != null) {
            return record(household, batch, rowNumber, raw, parsed, ImportRecordStatus.POSSIBLE_DUPLICATE,
                    possibleExisting, "POSSIBLE_DUPLICATE", "A matching date, amount and description already exist");
        }
        return record(household, batch, rowNumber, raw, parsed, ImportRecordStatus.READY,
                null, null, null);
    }

    private ImportRecord record(Household household, ImportBatch batch, int rowNumber, RawCsvRow raw,
            ParsedRow parsed, ImportRecordStatus status, FinancialTransaction candidate,
            String errorCode, String errorMessage) {
        ImportRecord record = new ImportRecord(household, batch, rowNumber, raw.serialized(), raw.fields(),
                parsed.interpretedFields(), parsed.fingerprint(), status, parsed.transactionDate(), parsed.processedDate(),
                parsed.description(), parsed.amount(), parsed.currency(), parsed.type().name(), parsed.externalId(),
                candidate, errorCode, errorMessage);
        if (status == ImportRecordStatus.DUPLICATE) record.markDuplicate(candidate);
        return record;
    }

    private boolean matches(ParsedRow row, ImportRecord previous) {
        return row.transactionDate().equals(previous.getTransactionDate())
                && row.amount().compareTo(previous.getAmount()) == 0
                && row.currency().equals(previous.getCurrency())
                && row.type().name().equals(previous.getTransactionType())
                && row.normalizedDescription().equals(normalizeDescription(previous.getDescriptionOriginal()));
    }

    private boolean matches(ParsedRow row, FinancialTransaction previous) {
        return row.transactionDate().equals(previous.getTransactionDate())
                && row.amount().compareTo(previous.getAmount()) == 0
                && row.currency().equals(previous.getCurrency())
                && row.type() == previous.getType()
                && row.normalizedDescription().equals(previous.getDescriptionNormalized());
    }

    private boolean matches(ImportRecord row, FinancialTransaction previous) {
        return row.getTransactionDate().equals(previous.getTransactionDate())
                && row.getAmount().compareTo(previous.getAmount()) == 0
                && row.getCurrency().equals(previous.getCurrency())
                && row.getTransactionType().equals(previous.getType().name())
                && normalizeDescription(row.getDescriptionOriginal()).equals(previous.getDescriptionNormalized());
    }

    private ImportRecord invalidRecord(Household household, ImportBatch batch, int rowNumber,
            String raw, Map<String, String> rawFields, String code, String message) {
        return new ImportRecord(household, batch, rowNumber, raw, rawFields, Map.of(), null,
                ImportRecordStatus.INVALID, null, null, null, null, null, null, null, null, code, message);
    }

    private ParsedRow parseRow(ImportProfile profile, FinancialAccount account, Map<String, String> fields) {
        Map<String, String> mapping = profile.getColumnMapping();
        String dateValue = requiredField(fields, mapping.get("date"), "DATE_REQUIRED", "Date is required");
        LocalDate date;
        try {
            date = LocalDate.parse(dateValue, dateFormatter(profile));
        } catch (DateTimeParseException exception) {
            throw rowError("DATE_INVALID", "Date does not match the configured format");
        }
        LocalDate processedDate = null;
        if (mapping.containsKey("processedDate") && !blank(fields.get(mapping.get("processedDate")))) {
            try {
                processedDate = LocalDate.parse(fields.get(mapping.get("processedDate")).trim(), dateFormatter(profile));
            } catch (DateTimeParseException exception) {
                throw rowError("PROCESSED_DATE_INVALID", "Processing date does not match the configured format");
            }
        }
        String description = requiredField(fields, mapping.get("description"), "DESCRIPTION_REQUIRED", "Description is required");
        if (description.length() > 5000) throw rowError("DESCRIPTION_TOO_LONG", "Description exceeds the maximum length");
        AmountDecision decision = amountDecision(profile, account, fields);
        TransactionType type;
        BigDecimal postingDelta;
        if (account.getType() == FinancialAccountType.CREDIT_CARD) {
            if (!decision.outflow()) throw rowError("CARD_CREDIT_REQUIRES_REVIEW", "Credit card credits require an original purchase link");
            type = TransactionType.CARD_PURCHASE;
            postingDelta = decision.amount();
        } else if (decision.outflow()) {
            type = TransactionType.EXPENSE;
            postingDelta = decision.amount().negate();
        } else {
            type = TransactionType.INCOME;
            postingDelta = decision.amount();
        }
        String externalId = mapping.containsKey("externalId") ? clean(fields.get(mapping.get("externalId"))) : null;
        if (externalId != null && externalId.length() > 255) throw rowError("EXTERNAL_ID_TOO_LONG", "External id exceeds the maximum length");
        String normalizedDescription = normalizeDescription(description);
        String fingerprint = sha256(account.getId() + "|" + date + "|" + decision.amount().toPlainString()
                + "|" + account.getCurrency() + "|" + normalizedDescription + "|" + type);
        Map<String, String> interpreted = new LinkedHashMap<>();
        interpreted.put("transactionDate", date.toString());
        if (processedDate != null) interpreted.put("processedDate", processedDate.toString());
        interpreted.put("description", description);
        interpreted.put("normalizedDescription", normalizedDescription);
        interpreted.put("amount", decision.amount().toPlainString());
        interpreted.put("currency", account.getCurrency());
        interpreted.put("type", type.name());
        interpreted.put("balanceDelta", postingDelta.toPlainString());
        if (externalId != null) interpreted.put("externalId", externalId);
        return new ParsedRow(date, processedDate, description, normalizedDescription, decision.amount(),
                account.getCurrency(), type, postingDelta, externalId, fingerprint, Map.copyOf(interpreted));
    }

    private AmountDecision amountDecision(ImportProfile profile, FinancialAccount account, Map<String, String> fields) {
        if (profile.getSignConvention() == CsvSignConvention.DEBIT_CREDIT_COLUMNS) {
            BigDecimal debit = blank(fields.get(profile.getColumnMapping().get("debit")))
                    ? BigDecimal.ZERO : parseDecimal(fields.get(profile.getColumnMapping().get("debit")), profile);
            BigDecimal credit = blank(fields.get(profile.getColumnMapping().get("credit")))
                    ? BigDecimal.ZERO : parseDecimal(fields.get(profile.getColumnMapping().get("credit")), profile);
            if (debit.signum() < 0 || credit.signum() < 0 || (debit.signum() > 0 && credit.signum() > 0)) {
                throw rowError("AMOUNT_COLUMNS_INVALID", "Exactly one non-negative debit or credit amount is allowed");
            }
            if (debit.signum() == 0 && credit.signum() == 0) throw rowError("AMOUNT_REQUIRED", "A debit or credit amount is required");
            return new AmountDecision(debit.signum() > 0 ? debit : credit, debit.signum() > 0);
        }
        String amountColumn = profile.getColumnMapping().get("amount");
        BigDecimal signed = parseDecimal(requiredField(fields, amountColumn, "AMOUNT_REQUIRED", "Amount is required"), profile);
        if (signed.signum() == 0) throw rowError("AMOUNT_ZERO", "Amount cannot be zero");
        boolean outflow = profile.getSignConvention() == CsvSignConvention.NEGATIVE_IS_DEBIT
                ? signed.signum() < 0 : signed.signum() > 0;
        return new AmountDecision(signed.abs(), outflow);
    }

    private BigDecimal parseDecimal(String value, ImportProfile profile) {
        String text = value.trim();
        if (text.isEmpty()) throw rowError("AMOUNT_INVALID", "Amount is not a valid decimal value");
        String exponent = "";
        int exponentAt = -1;
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (current == 'e' || current == 'E') {
                if (exponentAt >= 0) throw rowError("AMOUNT_INVALID", "Amount has an invalid exponent");
                exponentAt = i;
            }
        }
        if (exponentAt >= 0) {
            String exponentDigits = text.substring(exponentAt + 1);
            if (!exponentDigits.matches("[+-]?[0-9]{1,3}")) {
                throw rowError("AMOUNT_INVALID", "Amount has an invalid exponent");
            }
            exponent = "E" + exponentDigits;
            text = text.substring(0, exponentAt);
        }

        String sign = "";
        if (text.startsWith("-") || text.startsWith("+")) {
            sign = text.substring(0, 1);
            text = text.substring(1);
        }
        String decimalSeparator = profile.getDecimalSeparator();
        int decimalAt = text.indexOf(decimalSeparator);
        if (decimalAt >= 0 && text.indexOf(decimalSeparator, decimalAt + 1) >= 0) {
            throw rowError("AMOUNT_INVALID", "Amount contains repeated decimal separators");
        }
        String integerPart = decimalAt < 0 ? text : text.substring(0, decimalAt);
        String fractionPart = decimalAt < 0 ? "" : text.substring(decimalAt + 1);
        if (integerPart.isEmpty() || (decimalAt >= 0 && fractionPart.isEmpty())) {
            throw rowError("AMOUNT_INVALID", "Amount has an incomplete integer or decimal part");
        }

        String normalizedInteger = integerPart;
        String groupingSeparator = profile.getGroupingSeparator();
        if (groupingSeparator != null && integerPart.contains(groupingSeparator)) {
            String[] groups = integerPart.split(java.util.regex.Pattern.quote(groupingSeparator), -1);
            if (groups.length < 2 || !groups[0].matches("[0-9]{1,3}")) {
                throw rowError("AMOUNT_INVALID", "Amount has malformed digit grouping");
            }
            for (int i = 1; i < groups.length; i++) {
                if (!groups[i].matches("[0-9]{3}")) {
                    throw rowError("AMOUNT_INVALID", "Amount has malformed digit grouping");
                }
            }
            normalizedInteger = String.join("", groups);
        } else if (!integerPart.matches("[0-9]+")) {
            throw rowError("AMOUNT_INVALID", "Amount contains invalid characters");
        }
        if (decimalAt >= 0 && !fractionPart.matches("[0-9]+")) {
            throw rowError("AMOUNT_INVALID", "Amount contains invalid fractional digits");
        }

        String normalized = sign + normalizedInteger + (decimalAt < 0 ? "" : "." + fractionPart) + exponent;
        final BigDecimal amount;
        try {
            amount = new BigDecimal(normalized);
        } catch (NumberFormatException exception) {
            throw rowError("AMOUNT_INVALID", "Amount is not a valid decimal value");
        }
        long integerDigits = Math.max(0L, (long) amount.precision() - amount.scale());
        if (amount.scale() > 4) {
            throw rowError("AMOUNT_PRECISION_INVALID", "Amount exceeds the four decimal place limit");
        }
        if (integerDigits > 15) {
            throw rowError("AMOUNT_INTEGER_DIGITS_EXCEEDED", "Amount exceeds the fifteen integer digit limit");
        }
        return amount;
    }

    private void validateHeaders(List<String> headers, ImportProfile profile) {
        if (headers.isEmpty() || headers.size() > MAX_COLUMNS) throw rowError("HEADER_INVALID", "CSV must have between 1 and 100 columns");
        if (headers.stream().anyMatch(header -> header == null || header.isBlank() || header.length() > 200)
                || headers.stream().distinct().count() != headers.size()) {
            throw rowError("HEADER_INVALID", "CSV headers must be non-empty, unique and at most 200 characters");
        }
        for (String configuredHeader : profile.getColumnMapping().values()) {
            if (!headers.contains(configuredHeader)) throw rowError("MAPPED_HEADER_MISSING", "A configured CSV header was not found");
        }
    }

    private CSVFormat csvFormat(ImportProfile profile) {
        return CSVFormat.RFC4180.builder()
                .setDelimiter(profile.getDelimiter().charAt(0))
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(false)
                .setAllowMissingColumnNames(false)
                .get();
    }

    private DateTimeFormatter dateFormatter(ImportProfile profile) {
        return new DateTimeFormatterBuilder().appendPattern(profile.getDateFormat())
                .parseDefaulting(ChronoField.ERA, IsoEra.CE.getValue())
                .toFormatter(Locale.ROOT).withResolverStyle(ResolverStyle.STRICT);
    }

    private RawCsvRow rawRow(CSVRecord record, List<String> headers, String delimiter) {
        Map<String, String> fields = new LinkedHashMap<>();
        List<String> values = new ArrayList<>();
        for (int i = 0; i < record.size(); i++) {
            String value = record.get(i);
            if (value == null) value = "";
            if (value.length() > MAX_CELL_CHARS) throw rowError("CELL_TOO_LONG", "CSV cell exceeds the maximum length");
            values.add(value);
            if (i < headers.size()) fields.put(headers.get(i), value);
        }
        String serialized = values.stream().map(value -> "\"" + value.replace("\"", "\"\"") + "\"")
                .collect(java.util.stream.Collectors.joining(delimiter));
        return new RawCsvRow(Map.copyOf(fields), serialized);
    }

    private String requiredField(Map<String, String> fields, String column, String code, String message) {
        if (column == null || blank(fields.get(column))) throw rowError(code, message);
        return fields.get(column).trim();
    }

    private String normalizeDescription(String description) {
        String decomposed = Normalizer.normalize(description, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return decomposed.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll(" +", " ");
    }
    private boolean blank(String value) { return value == null || value.isBlank(); }
    private String clean(String value) { return value == null || value.isBlank() ? null : value.trim(); }

    private String decodeUtf8(byte[] fileContent) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(fileContent)).toString();
    }
    private String safeFileName(String name) {
        if (name == null || name.isBlank()) return "extrato.csv";
        String normalized = name.replace('\\', '/');
        normalized = normalized.substring(normalized.lastIndexOf('/') + 1).replaceAll("[\\r\\n\\p{Cntrl}]", "_").trim();
        if (normalized.isBlank()) return "extrato.csv";
        return normalized.length() > 255 ? normalized.substring(0, 255) : normalized;
    }
    private String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
    private String sha256(String data) { return sha256(data.getBytes(StandardCharsets.UTF_8)); }
    private RowValidationException rowError(String code, String message) { return new RowValidationException(code, message); }

    private record RawCsvRow(Map<String, String> fields, String serialized) {}
    private record AmountDecision(BigDecimal amount, boolean outflow) {}
    private record ParsedRow(LocalDate transactionDate, LocalDate processedDate, String description,
            String normalizedDescription, BigDecimal amount, String currency, TransactionType type,
            BigDecimal postingDelta, String externalId, String fingerprint, Map<String, String> interpretedFields) {}

    private static final class PreviewCounts {
        private int totalRows;
        private int duplicateRows;
        private int invalidRows;
        private boolean failed;
    }

    private static final class RowValidationException extends RuntimeException {
        private final String code;
        private RowValidationException(String code, String message) { super(message); this.code = code; }
        private String code() { return code; }
    }
}
