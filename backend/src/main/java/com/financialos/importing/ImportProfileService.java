package com.financialos.importing;

import com.financialos.finance.FinancialAccount;
import com.financialos.finance.FinancialAccountRepository;
import com.financialos.household.Household;
import com.financialos.household.HouseholdRepository;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ImportProfileService {
    private static final Set<String> ALLOWED_MAPPINGS = Set.of(
            "date", "processedDate", "description", "amount", "debit", "credit", "externalId");
    private final ImportProfileRepository profiles;
    private final FinancialAccountRepository accounts;
    private final HouseholdRepository households;

    public ImportProfileService(ImportProfileRepository profiles, FinancialAccountRepository accounts,
            HouseholdRepository households) {
        this.profiles = profiles;
        this.accounts = accounts;
        this.households = households;
    }

    @Transactional
    public ImportProfile create(UUID householdId, UUID accountId, String name, String delimiter,
            String decimalSeparator, String groupingSeparator, String dateFormat,
            CsvSignConvention signConvention, Map<String, String> mapping) {
        Household household = households.findById(householdId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        FinancialAccount account = accountId == null ? null : accounts.findByHouseholdIdAndId(householdId, accountId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        validate(name, delimiter, decimalSeparator, groupingSeparator, dateFormat, signConvention, mapping);
        return profiles.save(new ImportProfile(household, account, name.trim(), delimiter,
                decimalSeparator, groupingSeparator, dateFormat, signConvention, mapping));
    }

    @Transactional(readOnly = true)
    public java.util.List<ImportProfile> list(UUID householdId) {
        return profiles.findAllByHouseholdIdOrderByName(householdId);
    }

    ImportProfile require(UUID householdId, UUID id) {
        return profiles.findByHouseholdIdAndId(householdId, id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    static void validate(String name, String delimiter, String decimalSeparator, String groupingSeparator,
            String dateFormat, CsvSignConvention convention, Map<String, String> mapping) {
        if (name == null || name.isBlank() || name.trim().length() > 120) throw badRequest("Invalid profile name");
        if (oneCharacter(delimiter) == null || delimiter.equals("\r") || delimiter.equals("\n") || delimiter.equals("\"")) {
            throw badRequest("Delimiter must be one non-quote character");
        }
        if (oneCharacter(decimalSeparator) == null || Character.isDigit(decimalSeparator.charAt(0))
                || decimalSeparator.charAt(0) == '\r' || decimalSeparator.charAt(0) == '\n'
                || decimalSeparator.charAt(0) == '"' || decimalSeparator.equals("e") || decimalSeparator.equals("E")
                || decimalSeparator.equals("+") || decimalSeparator.equals("-")) {
            throw badRequest("Decimal separator must be one punctuation character");
        }
        if (groupingSeparator != null && (oneCharacter(groupingSeparator) == null
                || groupingSeparator.equals("\r") || groupingSeparator.equals("\n") || groupingSeparator.equals("\"")
                || groupingSeparator.equals("e") || groupingSeparator.equals("E")
                || groupingSeparator.equals("+") || groupingSeparator.equals("-"))) {
            throw badRequest("Grouping separator must be one character or empty");
        }
        if (delimiter.equals(decimalSeparator) || (groupingSeparator != null
                && (delimiter.equals(groupingSeparator) || decimalSeparator.equals(groupingSeparator)))) {
            throw badRequest("CSV separators must be different");
        }
        if (dateFormat == null || dateFormat.isBlank() || dateFormat.length() > 64) throw badRequest("Invalid date format");
        try {
            DateTimeFormatter.ofPattern(dateFormat).withResolverStyle(ResolverStyle.STRICT);
        } catch (IllegalArgumentException exception) {
            throw badRequest("Invalid date format pattern");
        }
        if (convention == null || mapping == null) throw badRequest("Sign convention and column mapping are required");
        if (!ALLOWED_MAPPINGS.containsAll(mapping.keySet())) throw badRequest("Unsupported column mapping key");
        if (mapping.values().stream().anyMatch(value -> value == null || value.isBlank() || value.length() > 200)) {
            throw badRequest("Mapped CSV header names must be non-empty and at most 200 characters");
        }
        if (!mapping.containsKey("date") || !mapping.containsKey("description")) {
            throw badRequest("Date and description columns must be mapped");
        }
        if (convention == CsvSignConvention.DEBIT_CREDIT_COLUMNS) {
            if (!mapping.containsKey("debit") || !mapping.containsKey("credit")) {
                throw badRequest("Debit and credit columns must be mapped for this sign convention");
            }
        } else if (!mapping.containsKey("amount")) {
            throw badRequest("Amount column must be mapped for this sign convention");
        }
        if (mapping.values().stream().distinct().count() != mapping.size()) {
            throw badRequest("Each canonical field must map to a distinct CSV header");
        }
    }

    private static String oneCharacter(String value) {
        return value != null && value.length() == 1 ? value : null;
    }
    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
