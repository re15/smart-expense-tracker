package com.expensetracker.imports;

import com.expensetracker.common.BadRequestException;
import java.util.List;

/**
 * Which CSV column holds what. Either {@code amountColumn} (signed) or {@code debitColumn} and/or
 * {@code creditColumn} must be set. {@code positiveIsExpense} is for credit-card exports, which list
 * purchases as positive numbers.
 */
public record ColumnMapping(
        String dateColumn,
        String descriptionColumn,
        String amountColumn,
        String debitColumn,
        String creditColumn,
        String currencyColumn,
        String dateFormat,
        boolean decimalComma,
        boolean positiveIsExpense,
        /* Used when there is no currency column; defaults to the user's base currency. */
        String defaultCurrency) {

    void validate(List<String> headers) {
        require(dateColumn, "date", headers);
        require(descriptionColumn, "description", headers);
        if (amountColumn == null && debitColumn == null && creditColumn == null) {
            throw new BadRequestException("Choose an amount column, or debit and credit columns");
        }
        optional(amountColumn, headers);
        optional(debitColumn, headers);
        optional(creditColumn, headers);
        optional(currencyColumn, headers);
        if (dateFormat == null || !CsvStatementParser.DATE_FORMATS.contains(dateFormat)) {
            throw new BadRequestException("Choose a date format: one of " + CsvStatementParser.DATE_FORMATS);
        }
    }

    private static void require(String column, String what, List<String> headers) {
        if (column == null || column.isBlank()) {
            throw new BadRequestException("Choose the " + what + " column");
        }
        optional(column, headers);
    }

    private static void optional(String column, List<String> headers) {
        if (column != null && !headers.contains(column)) {
            throw new BadRequestException("Column \"" + column + "\" is not in the file");
        }
    }
}
