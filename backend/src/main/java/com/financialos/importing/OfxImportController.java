package com.financialos.importing;
import com.financialos.finance.FinancialCoreAccess;
import java.io.IOException;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
@RestController @RequestMapping("/api/households/{householdId}/imports/ofx")
public class OfxImportController{
 private final FinancialCoreAccess access;private final OfxImportService imports;private final CsvImportService common;
 public OfxImportController(FinancialCoreAccess a,OfxImportService i,CsvImportService c){access=a;imports=i;common=c;}
 @PostMapping("/preview") @ResponseStatus(HttpStatus.CREATED)
 public CsvImportController.BatchResponse preview(@PathVariable UUID householdId,@AuthenticationPrincipal UserDetails p,@RequestParam UUID accountId,@RequestParam("file") MultipartFile file){
  var actor=access.requireMember(householdId,p.getUsername(),true);if(file.getSize()>5L*1024*1024)throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,"OFX exceeds the local 5 MB upload limit");
  try{var batch=imports.preview(householdId,actor,accountId,file.getOriginalFilename(),file.getBytes());return CsvImportController.BatchResponse.from(batch,common.sample(householdId,batch.getId()));}
  catch(IOException e){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"OFX upload could not be read");}
 }
 @PostMapping("/{batchId}/confirm") public CsvImportController.BatchResponse confirm(@PathVariable UUID householdId,@PathVariable UUID batchId,@AuthenticationPrincipal UserDetails p,@RequestBody(required=false) CsvImportController.ConfirmRequest request){access.requireMember(householdId,p.getUsername(),true);var batch=imports.confirm(householdId,batchId,request==null?Set.of():request.includePossibleDuplicateRecordIds());return CsvImportController.BatchResponse.from(batch,common.sample(householdId,batchId));}
}
