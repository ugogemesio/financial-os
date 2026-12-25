package com.financialos.importing;

import com.financialos.finance.FinancialCoreAccess;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/households/{householdId}/imports")
public class CsvImportController {
    private final FinancialCoreAccess access;
    private final CsvImportService imports;

    public CsvImportController(FinancialCoreAccess access, CsvImportService imports) {
        this.access = access;
        this.imports = imports;
    }

    @PostMapping("/csv/preview")
    @ResponseStatus(HttpStatus.CREATED)
    public BatchResponse preview(@PathVariable UUID householdId, @AuthenticationPrincipal UserDetails principal,
            @RequestParam UUID accountId, @RequestParam UUID profileId, @RequestParam("file") MultipartFile file) {
        var actor = access.requireMember(householdId, principal.getUsername(), true);
        if (file.getSize() > 5L * 1024 * 1024) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "CSV exceeds the local 5 MB upload limit");
        }
        try {
            ImportBatch batch = imports.preview(householdId, actor, accountId, profileId,
                    file.getOriginalFilename(), file.getBytes());
            return BatchResponse.from(batch, imports.sample(householdId, batch.getId()));
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CSV upload could not be read");
        }
    }

    @GetMapping("/{batchId}")
    public BatchResponse get(@PathVariable UUID householdId, @PathVariable UUID batchId,
            @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        return BatchResponse.from(imports.get(householdId, batchId), imports.sample(householdId, batchId));
    }

    @GetMapping("/{batchId}/records")
    public List<RecordResponse> records(@PathVariable UUID householdId, @PathVariable UUID batchId,
            @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), false);
        return imports.allRecords(householdId, batchId).stream().map(RecordResponse::from).toList();
    }

    @PostMapping("/{batchId}/confirm")
    public BatchResponse confirm(@PathVariable UUID householdId, @PathVariable UUID batchId,
            @AuthenticationPrincipal UserDetails principal,
            @RequestBody(required = false) ConfirmRequest request) {
        access.requireMember(householdId, principal.getUsername(), true);
        Set<UUID> includeDuplicates = request == null || request.includePossibleDuplicateRecordIds() == null
                ? Set.of() : request.includePossibleDuplicateRecordIds();
        ImportBatch batch = imports.confirm(householdId, batchId, includeDuplicates);
        return BatchResponse.from(batch, imports.sample(householdId, batchId));
    }

    @PostMapping("/{batchId}/cancel")
    public BatchResponse cancel(@PathVariable UUID householdId, @PathVariable UUID batchId,
            @AuthenticationPrincipal UserDetails principal) {
        access.requireMember(householdId, principal.getUsername(), true);
        ImportBatch batch = imports.cancel(householdId, batchId);
        return BatchResponse.from(batch, imports.sample(householdId, batchId));
    }

    public record ConfirmRequest(Set<UUID> includePossibleDuplicateRecordIds) {}
    public record BatchResponse(UUID id, UUID accountId, UUID profileId, String fileName, String fileSha256,
            String parserVersion, ImportFormat format, ImportBatchStatus status, int totalRows, int importedRows,
            int duplicateRows, int invalidRows, Instant createdAt, Instant confirmedAt,
            List<RecordResponse> sample) {
        static BatchResponse from(ImportBatch batch, List<ImportRecord> records) {
            return new BatchResponse(batch.getId(), batch.getAccount().getId(),
                    batch.getProfile() == null ? null : batch.getProfile().getId(),
                    batch.getFileName(), batch.getFileSha256(), batch.getParserVersion(), batch.getFormat(), batch.getStatus(),
                    batch.getTotalRows(), batch.getImportedRows(), batch.getDuplicateRows(), batch.getInvalidRows(),
                    batch.getCreatedAt(), batch.getConfirmedAt(), records.stream().map(RecordResponse::from).toList());
        }
    }
    public record RecordResponse(UUID id, int rowNumber, String rawRecord, Map<String, String> rawFields,
            Map<String, String> interpretedFields, String rowFingerprint, ImportRecordStatus status,
            LocalDate transactionDate, LocalDate processedDate, String descriptionOriginal, BigDecimal amount,
            String currency, String transactionType, String externalId, UUID duplicateCandidateTransactionId,
            UUID transactionId, String errorCode, String errorMessage) {
        static RecordResponse from(ImportRecord record) {
            return new RecordResponse(record.getId(), record.getRowNumber(), record.getRawRecord(), record.getRawFields(),
                    record.getInterpretedFields(), record.getRowFingerprint(), record.getStatus(),
                    record.getTransactionDate(), record.getProcessedDate(), record.getDescriptionOriginal(),
                    record.getAmount(), record.getCurrency(), record.getTransactionType(), record.getExternalId(),
                    record.getDuplicateCandidate() == null ? null : record.getDuplicateCandidate().getId(),
                    record.getTransaction() == null ? null : record.getTransaction().getId(),
                    record.getErrorCode(), record.getErrorMessage());
        }
    }
}
