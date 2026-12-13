package com.expensetracker.imports;

import com.expensetracker.auth.AuthService;
import com.expensetracker.auth.User;
import com.expensetracker.category.Categorizer;
import com.expensetracker.category.Category;
import com.expensetracker.category.CategoryRepository;
import com.expensetracker.category.CategoryService;
import com.expensetracker.common.BadRequestException;
import com.expensetracker.common.ExternalServiceException;
import com.expensetracker.common.NotFoundException;
import com.expensetracker.fx.FxService;
import com.expensetracker.imports.CsvStatementParser.ParsedRow;
import com.expensetracker.transaction.Fingerprints;
import com.expensetracker.transaction.TransactionRepository;
import com.expensetracker.transaction.TransactionsChangedEvent;
import com.expensetracker.transaction.TxnType;
import java.math.BigDecimal;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.sql.Date;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Turns a bank CSV into transactions: parse, validate currencies, fetch exchange rates (one API call per
 * foreign currency), skip duplicates, categorise, and insert in one database transaction so an import
 * is all-or-nothing. Row-level problems don't fail the import; they're reported back with the row number.
 */
@Service
public class ImportService {

    private static final Logger log = LoggerFactory.getLogger(ImportService.class);
    private static final int MAX_REPORTED_ERRORS = 200;

    private final AuthService authService;
    private final CategoryService categoryService;
    private final CategoryRepository categories;
    private final TransactionRepository transactions;
    private final ImportBatchRepository batches;
    private final FxService fx;
    private final NamedParameterJdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final int maxRows;

    public ImportService(AuthService authService, CategoryService categoryService, CategoryRepository categories,
            TransactionRepository transactions, ImportBatchRepository batches, FxService fx,
            NamedParameterJdbcTemplate jdbc, ApplicationEventPublisher events,
            com.expensetracker.config.AppProperties properties) {
        this.authService = authService;
        this.categoryService = categoryService;
        this.categories = categories;
        this.transactions = transactions;
        this.batches = batches;
        this.fx = fx;
        this.jdbc = jdbc;
        this.events = events;
        this.maxRows = properties.imports().maxRows();
    }

    public record RowError(int row, String message) {
    }

    public record ImportResult(Long batchId, boolean dryRun, int totalRows, int imported, int duplicates, int failed,
            int categorized, Map<String, Integer> byCurrency, LocalDate firstDate, LocalDate lastDate,
            List<RowError> errors) {
    }

    public record BatchResponse(Long id, String fileName, int totalRows, int imported, int duplicates, int failed,
            int categorized, Instant createdAt) {
        static BatchResponse from(ImportBatch b) {
            return new BatchResponse(b.getId(), b.getFileName(), b.getTotalRows(), b.getImported(), b.getDuplicates(),
                    b.getFailed(), b.getCategorized(), b.getCreatedAt());
        }
    }

    public CsvStatementParser.Detection preview(byte[] file) {
        return CsvStatementParser.detect(decode(file));
    }

    @Transactional
    public ImportResult importFile(Long ownerId, String fileName, byte[] file, ColumnMapping mapping, boolean dryRun) {
        User user = authService.get(ownerId);
        String base = user.getBaseCurrency();
        String defaultCurrency = mapping.defaultCurrency() == null || mapping.defaultCurrency().isBlank()
                ? base : fx.requireSupported(mapping.defaultCurrency());
        List<ParsedRow> parsed = CsvStatementParser.parse(decode(file), mapping, defaultCurrency, maxRows);

        List<RowError> errors = new ArrayList<>();
        List<ParsedRow> valid = new ArrayList<>();
        Set<String> supported = fx.currencies().keySet();
        for (ParsedRow row : parsed) {
            if (!row.ok()) {
                errors.add(new RowError(row.rowNumber(), row.error()));
            } else if (!supported.contains(row.currency())) {
                errors.add(new RowError(row.rowNumber(), "Currency \"" + row.currency() + "\" is not supported"));
            } else {
                valid.add(row);
            }
        }

        // Exchange rates: one batched lookup per currency. If one currency's rates are unavailable,
        // only its rows fail.
        Map<String, Map<LocalDate, BigDecimal>> rates = new HashMap<>();
        Map<String, List<ParsedRow>> byCurrency = valid.stream().collect(Collectors.groupingBy(ParsedRow::currency));
        for (var entry : byCurrency.entrySet()) {
            try {
                rates.put(entry.getKey(), fx.rates(entry.getKey(), base,
                        entry.getValue().stream().map(ParsedRow::date).collect(Collectors.toSet())));
            } catch (ExternalServiceException | BadRequestException ex) {
                entry.getValue().forEach(r -> errors.add(new RowError(r.rowNumber(),
                        "No " + entry.getKey() + "→" + base + " exchange rate: " + ex.getMessage())));
            }
        }
        valid.removeIf(r -> !rates.containsKey(r.currency()));

        // Duplicates: compare against what's already stored, counting occurrences, so re-importing a
        // statement adds nothing but two identical coffees on the same day are both kept.
        List<String> fingerprints = valid.stream()
                .map(r -> Fingerprints.of(r.date(), r.type(), r.amount(), r.currency(), r.description())).toList();
        Map<String, Long> existing = existingCounts(ownerId, new HashSet<>(fingerprints));
        Map<String, Long> seen = new HashMap<>();
        Categorizer categorizer = categoryService.categorizer(ownerId);
        Map<Long, TxnType> kinds = new HashMap<>();
        categories.findByOwnerIdOrderByKindAscNameAsc(ownerId).forEach(c -> kinds.put(c.getId(), c.getKind()));

        List<MapSqlParameterSource> inserts = new ArrayList<>();
        Map<String, Integer> currencyCounts = new HashMap<>();
        int duplicates = 0;
        int categorized = 0;
        LocalDate first = null;
        LocalDate last = null;
        for (int i = 0; i < valid.size(); i++) {
            ParsedRow r = valid.get(i);
            String fp = fingerprints.get(i);
            long occurrence = seen.merge(fp, 1L, Long::sum);
            if (occurrence <= existing.getOrDefault(fp, 0L)) {
                duplicates++;
                continue;
            }
            BigDecimal rate = rates.get(r.currency()).get(r.date());
            Long categoryId = categorizer.categorize(r.description()).filter(c -> kinds.get(c) == r.type())
                    .orElse(null);
            if (categoryId != null) {
                categorized++;
            }
            currencyCounts.merge(r.currency(), 1, Integer::sum);
            first = first == null || r.date().isBefore(first) ? r.date() : first;
            last = last == null || r.date().isAfter(last) ? r.date() : last;
            inserts.add(new MapSqlParameterSource()
                    .addValue("owner", ownerId).addValue("category", categoryId)
                    .addValue("date", Date.valueOf(r.date())).addValue("description", r.description())
                    .addValue("type", r.type().name()).addValue("amount", r.amount())
                    .addValue("currency", r.currency()).addValue("rate", rate)
                    .addValue("base", FxService.convert(r.amount(), rate)).addValue("fp", fp));
        }

        errors.sort((a, b) -> Integer.compare(a.row(), b.row()));
        List<RowError> reported = errors.size() > MAX_REPORTED_ERRORS ? errors.subList(0, MAX_REPORTED_ERRORS) : errors;
        if (dryRun) {
            return new ImportResult(null, true, parsed.size(), inserts.size(), duplicates, errors.size(), categorized,
                    currencyCounts, first, last, reported);
        }

        ImportBatch batch = new ImportBatch();
        batch.setOwnerId(ownerId);
        batch.setFileName(fileName == null || fileName.isBlank() ? "statement.csv" : truncate(fileName, 255));
        batch.setTotalRows(parsed.size());
        batch.setImported(inserts.size());
        batch.setDuplicates(duplicates);
        batch.setFailed(errors.size());
        batch.setCategorized(categorized);
        batches.saveAndFlush(batch);

        if (!inserts.isEmpty()) {
            inserts.forEach(p -> p.addValue("batch", batch.getId()));
            // JDBC batch insert: far faster than saving thousands of JPA entities one by one.
            jdbc.batchUpdate("""
                    INSERT INTO transactions (owner_id, category_id, import_batch_id, txn_date, description, type,
                                              amount, currency, fx_rate, amount_base, fingerprint)
                    VALUES (:owner, :category, :batch, :date, :description, :type, :amount, :currency, :rate,
                            :base, :fp)
                    """, inserts.toArray(MapSqlParameterSource[]::new));
            events.publishEvent(new TransactionsChangedEvent(ownerId));
        }
        log.info("Import {} for user {}: {} rows, {} imported, {} duplicates, {} failed", batch.getId(), ownerId,
                parsed.size(), inserts.size(), duplicates, errors.size());
        return new ImportResult(batch.getId(), false, parsed.size(), inserts.size(), duplicates, errors.size(),
                categorized, currencyCounts, first, last, reported);
    }

    @Transactional(readOnly = true)
    public List<BatchResponse> list(Long ownerId) {
        return batches.findTop20ByOwnerIdOrderByCreatedAtDesc(ownerId).stream().map(BatchResponse::from).toList();
    }

    /** Undo an import: deletes the batch and every transaction it created. */
    @Transactional
    public void undo(Long ownerId, Long batchId) {
        ImportBatch batch = batches.findByIdAndOwnerId(batchId, ownerId)
                .orElseThrow(() -> new NotFoundException("Import " + batchId + " not found"));
        batches.delete(batch);
        events.publishEvent(new TransactionsChangedEvent(ownerId));
    }

    private Map<String, Long> existingCounts(Long ownerId, Set<String> fingerprints) {
        Map<String, Long> counts = new HashMap<>();
        List<String> all = new ArrayList<>(fingerprints);
        for (int i = 0; i < all.size(); i += 1000) {
            for (Object[] row : transactions.countByFingerprints(ownerId, all.subList(i, Math.min(all.size(), i + 1000)))) {
                counts.put((String) row[0], (Long) row[1]);
            }
        }
        return counts;
    }

    /** UTF-8, falling back to Windows-1252, which many banks still export. */
    static String decode(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new BadRequestException("The file is empty");
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException ex) {
            return new String(bytes, java.nio.charset.Charset.forName("windows-1252"));
        }
    }

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
