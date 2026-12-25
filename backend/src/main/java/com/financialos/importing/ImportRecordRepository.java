package com.financialos.importing;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ImportRecordRepository extends JpaRepository<ImportRecord, UUID> {
    List<ImportRecord> findAllByHouseholdIdAndBatchIdOrderByRowNumber(UUID householdId, UUID batchId);
    List<ImportRecord> findTop100ByHouseholdIdAndBatchIdOrderByRowNumber(UUID householdId, UUID batchId);
    long countByHouseholdIdAndBatchIdAndStatus(UUID householdId, UUID batchId, ImportRecordStatus status);

    @Query("select r from ImportRecord r where r.household.id = :householdId " +
            "and r.batch.account.id = :accountId and r.batch.id <> :batchId and r.batch.fileSha256 = :fileHash and r.rowNumber = :rowNumber " +
            "and r.batch.status in (com.financialos.importing.ImportBatchStatus.CONFIRMED, com.financialos.importing.ImportBatchStatus.PARTIAL) " +
            "and r.status in (com.financialos.importing.ImportRecordStatus.IMPORTED, com.financialos.importing.ImportRecordStatus.DUPLICATE)")
    List<ImportRecord> findPriorSameFileRecords(@Param("householdId") UUID householdId,
            @Param("accountId") UUID accountId, @Param("batchId") UUID batchId, @Param("fileHash") String fileHash,
            @Param("rowNumber") int rowNumber);
}
