package com.expensetracker.imports;

import com.expensetracker.auth.AuthUtils;
import com.expensetracker.common.BadRequestException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/imports")
@Tag(name = "CSV import")
public class ImportController {

    private final ImportService service;

    public ImportController(ImportService service) {
        this.service = service;
    }

    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Detect columns, date format and number style, and show the first rows")
    public CsvStatementParser.Detection preview(@RequestPart("file") MultipartFile file) {
        return service.preview(bytes(file));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Import a CSV with a column mapping. dryRun=true reports what would happen without saving.")
    public ImportService.ImportResult importFile(@AuthenticationPrincipal Jwt jwt,
            @RequestPart("file") MultipartFile file, @RequestPart("mapping") ColumnMapping mapping,
            @RequestParam(defaultValue = "false") boolean dryRun) {
        return service.importFile(AuthUtils.userId(jwt), file.getOriginalFilename(), bytes(file), mapping, dryRun);
    }

    @GetMapping
    @Operation(summary = "Recent imports")
    public List<ImportService.BatchResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return service.list(AuthUtils.userId(jwt));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Undo an import: removes every transaction it added")
    public void undo(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        service.undo(AuthUtils.userId(jwt), id);
    }

    private static byte[] bytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException ex) {
            throw new BadRequestException("Could not read the uploaded file");
        }
    }
}
