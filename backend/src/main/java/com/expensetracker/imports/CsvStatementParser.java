package com.expensetracker.imports;

import com.expensetracker.common.BadRequestException;
import com.expensetracker.transaction.TxnType;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/**
 * Reads bank-statement CSVs, which vary a lot between banks: comma, semicolon or tab separated;
 * dates as 2024-03-01, 01/03/2024, 03/01/2024 or 1 Mar 2024; amounts as -12.50, 12,50, (12.50),
 * "1.234,56" or split into debit and credit columns. {@link #detect} suggests a mapping, which the
 * user confirms in the UI, then {@link #parse} turns every row into a value or a row-level error.
 * Pure: no Spring, no database.
 */
public final class CsvStatementParser {

    public static final List<String> DATE_FORMATS = List.of("yyyy-MM-dd", "dd/MM/yyyy", "MM/dd/yyyy", "dd.MM.yyyy",
            "dd-MM-yyyy", "yyyy/MM/dd", "d MMM yyyy", "MMM d, yyyy", "dd/MM/yy", "MM/dd/yy");

    private static final Pattern DATE_HEADER = Pattern.compile("(?i).*(date|posted|booking|datum|fecha|buchung|valuta|wertstellung).*");
    private static final Pattern DESC_HEADER = Pattern.compile(
            "(?i).*(description|details|narrative|payee|merchant|memo|particulars|counterparty|name|reference|verwendungszweck|beschreibung|concepto|libell).*");
    private static final Pattern AMOUNT_HEADER = Pattern.compile("(?i)^\\s*(amount|value|betrag|importe|sum)\\b.*");
    private static final Pattern DEBIT_HEADER = Pattern.compile("(?i).*(debit|withdrawal|paid out|money out|outflow).*");
    private static final Pattern CREDIT_HEADER = Pattern.compile("(?i).*(credit|deposit|paid in|money in|inflow).*");
    private static final Pattern CURRENCY_HEADER = Pattern.compile("(?i).*(currency|ccy|curr|w[äa]hrung|devise|moneda)\\b.*");

    public record Detection(List<String> headers, List<List<String>> sampleRows, int totalRows, char delimiter,
            ColumnMapping suggested, boolean dateFormatAmbiguous) {
    }

    public record ParsedRow(int rowNumber, LocalDate date, String description, TxnType type, BigDecimal amount,
            String currency, String error) {
        public boolean ok() {
            return error == null;
        }
    }

    private CsvStatementParser() {
    }

    // ---------------- detection ----------------

    public static Detection detect(String content) {
        String text = stripBom(content);
        char delimiter = detectDelimiter(text);
        List<CSVRecord> records = read(text, delimiter).stream().filter(r -> !blank(r)).toList();
        if (records.size() < 2) {
            throw new BadRequestException("The file needs a header row and at least one transaction");
        }
        List<String> headers = headers(records.get(0));
        List<List<String>> data = records.subList(1, records.size()).stream()
                .map(r -> r.stream().map(String::trim).toList()).toList();

        String date = find(headers, DATE_HEADER);
        String desc = find(headers, DESC_HEADER);
        String amount = find(headers, AMOUNT_HEADER);
        String debit = amount == null ? find(headers, DEBIT_HEADER) : null;
        String credit = amount == null ? find(headers, CREDIT_HEADER) : null;
        String currency = find(headers, CURRENCY_HEADER);
        if (desc != null && desc.equals(date)) {
            desc = null;
        }

        List<String> dateValues = column(headers, data, date);
        String format = null;
        boolean ambiguous = false;
        if (!dateValues.isEmpty()) {
            List<String> candidates = DATE_FORMATS.stream()
                    .filter(f -> dateValues.stream().allMatch(v -> tryDate(v, f) != null)).toList();
            if (!candidates.isEmpty()) {
                format = candidates.get(0);
                ambiguous = candidates.contains("dd/MM/yyyy") && candidates.contains("MM/dd/yyyy")
                        || candidates.contains("dd/MM/yy") && candidates.contains("MM/dd/yy");
            }
        }
        List<String> amountValues = new ArrayList<>();
        for (String col : new String[] {amount, debit, credit}) {
            amountValues.addAll(column(headers, data, col));
        }
        boolean decimalComma = looksLikeDecimalComma(amountValues);
        ColumnMapping suggested = new ColumnMapping(date, desc, amount, debit, credit, currency, format,
                decimalComma, false, null);
        return new Detection(headers, data.stream().limit(8).toList(), data.size(), delimiter, suggested, ambiguous);
    }

    // ---------------- parsing ----------------

    public static List<ParsedRow> parse(String content, ColumnMapping mapping, String defaultCurrency, int maxRows) {
        String text = stripBom(content);
        List<CSVRecord> records = read(text, detectDelimiter(text));
        while (!records.isEmpty() && blank(records.get(records.size() - 1))) {
            records = records.subList(0, records.size() - 1);
        }
        if (records.size() < 2) {
            throw new BadRequestException("The file needs a header row and at least one transaction");
        }
        if (records.stream().skip(1).filter(r -> !blank(r)).count() > maxRows) {
            throw new BadRequestException("The file has more than " + maxRows + " rows (the limit)"
                    + ". Split it into smaller files.");
        }
        List<String> headers = headers(records.get(0));
        mapping.validate(headers);
        Map<String, Integer> index = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            index.putIfAbsent(headers.get(i), i);
        }
        DateTimeFormatter formatter = formatter(mapping.dateFormat());
        List<ParsedRow> rows = new ArrayList<>();
        for (int i = 1; i < records.size(); i++) {
            CSVRecord record = records.get(i);
            int rowNumber = i + 1; // 1-based, counting the header like a spreadsheet does
            if (blank(record)) {
                continue;
            }
            rows.add(parseRow(record, rowNumber, mapping, index, formatter, defaultCurrency));
        }
        return rows;
    }

    private static ParsedRow parseRow(CSVRecord record, int rowNumber, ColumnMapping m, Map<String, Integer> index,
            DateTimeFormatter formatter, String defaultCurrency) {
        String rawDate = cell(record, index, m.dateColumn());
        String description = cell(record, index, m.descriptionColumn()).replaceAll("\\s+", " ");
        LocalDate date;
        try {
            date = LocalDate.parse(rawDate, formatter);
        } catch (DateTimeParseException ex) {
            return error(rowNumber, "Date \"" + rawDate + "\" doesn't match " + m.dateFormat());
        }
        if (description.isEmpty()) {
            return error(rowNumber, "Description is empty");
        }
        if (description.length() > 255) {
            description = description.substring(0, 255);
        }
        BigDecimal signed;
        try {
            if (m.amountColumn() != null) {
                signed = parseAmount(cell(record, index, m.amountColumn()), m.decimalComma());
                if (m.positiveIsExpense()) {
                    signed = signed.negate();
                }
            } else {
                String debit = cell(record, index, m.debitColumn());
                String credit = cell(record, index, m.creditColumn());
                BigDecimal out = debit.isEmpty() ? BigDecimal.ZERO : parseAmount(debit, m.decimalComma()).abs();
                BigDecimal in = credit.isEmpty() ? BigDecimal.ZERO : parseAmount(credit, m.decimalComma()).abs();
                signed = in.subtract(out);
            }
        } catch (NumberFormatException ex) {
            return error(rowNumber, ex.getMessage());
        }
        if (signed.signum() == 0) {
            return error(rowNumber, "Amount is zero");
        }
        String currency = m.currencyColumn() == null ? defaultCurrency
                : cell(record, index, m.currencyColumn()).toUpperCase(Locale.ROOT);
        if (currency.isEmpty()) {
            currency = defaultCurrency;
        }
        return new ParsedRow(rowNumber, date, description, signed.signum() < 0 ? TxnType.EXPENSE : TxnType.INCOME,
                signed.abs(), currency, null);
    }

    /**
     * Accepts "-1,234.56", "1.234,56" (with decimalComma), "(12.50)", "12.50-", "12.50 DR", "€ 12,50",
     * "+300". Returns a signed value; DR, brackets and a trailing minus mean negative.
     */
    public static BigDecimal parseAmount(String raw, boolean decimalComma) {
        if (raw == null || raw.isBlank()) {
            throw new NumberFormatException("Amount is empty");
        }
        String s = raw.trim().toUpperCase(Locale.ROOT);
        boolean negative = false;
        if (s.endsWith("DR")) {
            negative = true;
            s = s.substring(0, s.length() - 2).trim();
        } else if (s.endsWith("CR")) {
            s = s.substring(0, s.length() - 2).trim();
        }
        if (s.startsWith("(") && s.endsWith(")")) {
            negative = true;
            s = s.substring(1, s.length() - 1);
        }
        s = s.replaceAll("[^0-9,.\\-+]", "");
        if (s.endsWith("-")) {
            negative = !negative;
            s = s.substring(0, s.length() - 1);
        }
        if (s.startsWith("-")) {
            negative = !negative;
            s = s.substring(1);
        } else if (s.startsWith("+")) {
            s = s.substring(1);
        }
        s = decimalComma ? s.replace(".", "").replace(",", ".") : s.replace(",", "");
        if (!s.matches("\\d+(\\.\\d+)?")) {
            throw new NumberFormatException("Amount \"" + raw.trim() + "\" is not a number");
        }
        BigDecimal value = new BigDecimal(s);
        if (value.scale() > 2) {
            throw new NumberFormatException("Amount \"" + raw.trim() + "\" has more than 2 decimals");
        }
        return negative ? value.negate() : value;
    }

    // ---------------- helpers ----------------

    private static boolean blank(CSVRecord record) {
        return record.stream().allMatch(v -> v == null || v.isBlank());
    }

    static char detectDelimiter(String text) {
        String firstLine = text.lines().findFirst().orElse("");
        char best = ',';
        long bestCount = 0;
        for (char c : new char[] {',', ';', '\t', '|'}) {
            long count = countOutsideQuotes(firstLine, c);
            if (count > bestCount) {
                best = c;
                bestCount = count;
            }
        }
        return best;
    }

    private static long countOutsideQuotes(String line, char c) {
        long count = 0;
        boolean quoted = false;
        for (char ch : line.toCharArray()) {
            if (ch == '"') {
                quoted = !quoted;
            } else if (ch == c && !quoted) {
                count++;
            }
        }
        return count;
    }

    private static boolean looksLikeDecimalComma(List<String> values) {
        long comma = values.stream().filter(v -> v.matches(".*\\d,\\d{1,2}(\\s*\\D*)?$")).count();
        long dot = values.stream().filter(v -> v.matches(".*\\d\\.\\d{1,2}(\\s*\\D*)?$")).count();
        return comma > 0 && comma > dot;
    }

    private static List<CSVRecord> read(String text, char delimiter) {
        CSVFormat format = CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setIgnoreEmptyLines(false)
                .setTrim(true).get();
        try (CSVParser parser = CSVParser.parse(new StringReader(text), format)) {
            return parser.getRecords();
        } catch (IOException | java.io.UncheckedIOException | IllegalStateException ex) {
            throw new BadRequestException("This doesn't look like a valid CSV file: " + rootMessage(ex));
        }
    }

    private static String rootMessage(Throwable ex) {
        Throwable t = ex;
        while (t.getCause() != null) {
            t = t.getCause();
        }
        return t.getMessage();
    }

    private static List<String> headers(CSVRecord headerRow) {
        List<String> headers = new ArrayList<>();
        for (int i = 0; i < headerRow.size(); i++) {
            String h = headerRow.get(i).trim();
            headers.add(h.isEmpty() ? "Column " + (i + 1) : h);
        }
        return headers;
    }

    private static String find(List<String> headers, Pattern pattern) {
        return headers.stream().filter(h -> pattern.matcher(h).matches()).findFirst().orElse(null);
    }

    private static List<String> column(List<String> headers, List<List<String>> data, String header) {
        if (header == null) {
            return List.of();
        }
        int i = headers.indexOf(header);
        return data.stream().limit(50).filter(r -> r.size() > i).map(r -> r.get(i)).filter(v -> !v.isBlank()).toList();
    }

    private static String cell(CSVRecord record, Map<String, Integer> index, String column) {
        Integer i = index.get(column);
        return i == null || i >= record.size() ? "" : record.get(i).trim();
    }

    static LocalDate tryDate(String value, String format) {
        try {
            return LocalDate.parse(value.trim(), formatter(format));
        } catch (DateTimeParseException | IllegalArgumentException ex) {
            return null;
        }
    }

    static DateTimeFormatter formatter(String pattern) {
        return new DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern)
                .toFormatter(Locale.ENGLISH);
    }

    private static ParsedRow error(int rowNumber, String message) {
        return new ParsedRow(rowNumber, null, null, null, null, null, message);
    }

    private static String stripBom(String content) {
        return content.startsWith("﻿") ? content.substring(1) : content;
    }
}
