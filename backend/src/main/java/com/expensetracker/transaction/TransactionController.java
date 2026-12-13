package com.expensetracker.transaction;

import com.expensetracker.auth.AuthUtils;
import com.expensetracker.transaction.TransactionDtos.BulkRequest;
import com.expensetracker.transaction.TransactionDtos.BulkResult;
import com.expensetracker.transaction.TransactionDtos.CategoryChange;
import com.expensetracker.transaction.TransactionDtos.CategoryChangeResult;
import com.expensetracker.transaction.TransactionDtos.DismissRequest;
import com.expensetracker.transaction.TransactionDtos.DuplicateGroup;
import com.expensetracker.transaction.TransactionDtos.PageResponse;
import com.expensetracker.transaction.TransactionDtos.TransactionRequest;
import com.expensetracker.transaction.TransactionDtos.TransactionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.io.StringWriter;
import java.time.LocalDate;
import java.util.List;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Validated
@Tag(name = "Transactions")
public class TransactionController {

    private final TransactionService service;

    public TransactionController(TransactionService service) {
        this.service = service;
    }

    @GetMapping("/transactions")
    @Operation(summary = "Search transactions (newest first) with totals for the whole filtered set")
    public PageResponse<TransactionResponse> list(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Boolean uncategorized,
            @RequestParam(required = false) TxnType type,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Long importBatchId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "25") @Min(1) @Max(200) int size) {
        return service.list(AuthUtils.userId(jwt),
                new TransactionSpecs.Filter(from, to, categoryId, uncategorized, type, q, importBatchId), page, size);
    }

    @PostMapping("/transactions")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a transaction (converted to your base currency at that date's rate)")
    public TransactionResponse create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody TransactionRequest request) {
        return service.create(AuthUtils.userId(jwt), request);
    }

    @GetMapping("/transactions/{id}")
    public TransactionResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return service.get(AuthUtils.userId(jwt), id);
    }

    @PutMapping("/transactions/{id}")
    public TransactionResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody TransactionRequest request) {
        return service.update(AuthUtils.userId(jwt), id, request);
    }

    @DeleteMapping("/transactions/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        service.delete(AuthUtils.userId(jwt), id);
    }

    @PatchMapping("/transactions/{id}/category")
    @Operation(summary = "Change the category; with remember=true also creates a rule for this merchant")
    public CategoryChangeResult changeCategory(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @RequestBody CategoryChange change) {
        return service.changeCategory(AuthUtils.userId(jwt), id, change);
    }

    @PostMapping("/transactions/bulk")
    @Operation(summary = "Categorise or delete many transactions at once")
    public BulkResult bulk(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody BulkRequest request) {
        return new BulkResult(service.bulk(AuthUtils.userId(jwt), request));
    }

    @GetMapping("/transactions/duplicates")
    @Operation(summary = "Groups of likely duplicate transactions to review")
    public List<DuplicateGroup> duplicates(@AuthenticationPrincipal Jwt jwt) {
        return service.findDuplicates(AuthUtils.userId(jwt));
    }

    @PostMapping("/transactions/duplicates/dismiss")
    @Operation(summary = "Mark a group as \"not duplicates\" so it is no longer suggested")
    public BulkResult dismiss(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DismissRequest request) {
        return new BulkResult(service.dismissDuplicates(AuthUtils.userId(jwt), request.ids()));
    }

    @GetMapping(value = "/transactions/export", produces = "text/csv")
    @Operation(summary = "Download the filtered transactions as CSV")
    public ResponseEntity<String> export(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Boolean uncategorized,
            @RequestParam(required = false) TxnType type,
            @RequestParam(required = false) String q) throws IOException {
        Long ownerId = AuthUtils.userId(jwt);
        var filter = new TransactionSpecs.Filter(from, to, categoryId, uncategorized, type, q, null);
        TransactionService.Mapper mapper = service.mapper(ownerId);
        StringWriter out = new StringWriter();
        try (CSVPrinter csv = new CSVPrinter(out, CSVFormat.DEFAULT.builder()
                .setHeader("date", "description", "type", "amount", "currency", "fx_rate", "amount_base",
                        "category", "notes").get())) {
            for (Transaction t : service.findAll(ownerId, filter)) {
                csv.printRecord(t.getDate(), safe(t.getDescription()), t.getType(), t.getAmount(), t.getCurrency(),
                        t.getFxRate(), t.getAmountBase(), safe(mapper.categoryName(t.getCategoryId())),
                        safe(t.getNotes()));
            }
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"transactions.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(out.toString());
    }

    /** Stops spreadsheet formula injection: a cell starting with = + - @ is treated as text. */
    static String safe(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        char first = value.charAt(0);
        return first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r'
                ? "'" + value : value;
    }
}
