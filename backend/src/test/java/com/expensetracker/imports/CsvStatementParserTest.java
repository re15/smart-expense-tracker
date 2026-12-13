package com.expensetracker.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.expensetracker.common.BadRequestException;
import com.expensetracker.imports.CsvStatementParser.ParsedRow;
import com.expensetracker.transaction.TxnType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CsvStatementParserTest {

    private static final String UK_BANK = """
            Transaction Date,Details,Paid out,Paid in,Balance
            15/03/2024,CARD PAYMENT TO TESCO STORES,23.45,,1000.00
            16/03/2024,"SALARY, ACME LTD",,2500.00,3500.00
            17/03/2024,COFFEE,"1,234.50",,2265.50
            """;

    private static final String GERMAN_BANK = "﻿Buchungstag;Verwendungszweck;Betrag;Währung\n"
            + "01.03.2024;REWE Markt;-45,10;EUR\n"
            + "02.03.2024;Gehalt;\"3.100,00\";EUR\n";

    @Test
    void detectsDebitCreditColumnsAndUkDates() {
        var detection = CsvStatementParser.detect(UK_BANK);
        assertThat(detection.delimiter()).isEqualTo(',');
        assertThat(detection.totalRows()).isEqualTo(3);
        assertThat(detection.suggested().dateColumn()).isEqualTo("Transaction Date");
        assertThat(detection.suggested().descriptionColumn()).isEqualTo("Details");
        assertThat(detection.suggested().amountColumn()).isNull();
        assertThat(detection.suggested().debitColumn()).isEqualTo("Paid out");
        assertThat(detection.suggested().creditColumn()).isEqualTo("Paid in");
        assertThat(detection.suggested().dateFormat()).isEqualTo("dd/MM/yyyy");
        assertThat(detection.dateFormatAmbiguous()).isFalse(); // 15/03 can't be MM/dd
        assertThat(detection.suggested().decimalComma()).isFalse();
    }

    @Test
    void parsesDebitCreditRows() {
        List<ParsedRow> rows = CsvStatementParser.parse(UK_BANK, CsvStatementParser.detect(UK_BANK).suggested(), "GBP", 100);
        assertThat(rows).hasSize(3).allMatch(ParsedRow::ok);
        assertThat(rows.get(0)).extracting(ParsedRow::date, ParsedRow::type, ParsedRow::amount, ParsedRow::currency)
                .containsExactly(LocalDate.of(2024, 3, 15), TxnType.EXPENSE, new BigDecimal("23.45"), "GBP");
        assertThat(rows.get(1).type()).isEqualTo(TxnType.INCOME);
        assertThat(rows.get(1).description()).isEqualTo("SALARY, ACME LTD");
        assertThat(rows.get(2).amount()).isEqualByComparingTo("1234.50");
    }

    @Test
    void detectsSemicolonsDecimalCommaGermanDatesAndBom() {
        var detection = CsvStatementParser.detect(GERMAN_BANK);
        assertThat(detection.delimiter()).isEqualTo(';');
        assertThat(detection.headers().get(0)).isEqualTo("Buchungstag");
        assertThat(detection.suggested().dateColumn()).isEqualTo("Buchungstag");
        assertThat(detection.suggested().amountColumn()).isEqualTo("Betrag");
        assertThat(detection.suggested().currencyColumn()).isEqualTo("Währung");
        assertThat(detection.suggested().dateFormat()).isEqualTo("dd.MM.yyyy");
        assertThat(detection.suggested().decimalComma()).isTrue();

        var mapping = new ColumnMapping("Buchungstag", "Verwendungszweck", "Betrag", null, null, "Währung",
                "dd.MM.yyyy", true, false, null);
        List<ParsedRow> rows = CsvStatementParser.parse(GERMAN_BANK, mapping, "EUR", 100);
        assertThat(rows.get(0).amount()).isEqualByComparingTo("45.10");
        assertThat(rows.get(0).type()).isEqualTo(TxnType.EXPENSE);
        assertThat(rows.get(1).amount()).isEqualByComparingTo("3100.00");
        assertThat(rows.get(1).type()).isEqualTo(TxnType.INCOME);
    }

    @Test
    void flagsAmbiguousDayMonthOrder() {
        var detection = CsvStatementParser.detect("Date,Description,Amount\n03/04/2024,A,-1\n05/06/2024,B,-2\n");
        assertThat(detection.dateFormatAmbiguous()).isTrue();
    }

    @Test
    void reportsBadRowsWithoutFailingTheFile() {
        String csv = "Date,Description,Amount\n2024-03-01,OK,-10\n2024-13-45,Bad date,-5\n2024-03-02,,-5\n"
                + "2024-03-03,Zero,0\n2024-03-04,Text,abc\n\n2024-03-05,Fine,+20\n";
        var mapping = new ColumnMapping("Date", "Description", "Amount", null, null, null, "yyyy-MM-dd", false,
                false, null);
        List<ParsedRow> rows = CsvStatementParser.parse(csv, mapping, "EUR", 100);
        assertThat(rows).extracting(ParsedRow::rowNumber).containsExactly(2, 3, 4, 5, 6, 8);
        assertThat(rows).filteredOn(ParsedRow::ok).extracting(ParsedRow::description).containsExactly("OK", "Fine");
        assertThat(rows.get(1).error()).contains("doesn't match yyyy-MM-dd");
        assertThat(rows.get(2).error()).isEqualTo("Description is empty");
        assertThat(rows.get(3).error()).isEqualTo("Amount is zero");
        assertThat(rows.get(4).error()).contains("not a number");
    }

    @Test
    void creditCardExportsCanTreatPositiveAsSpending() {
        String csv = "Date,Description,Amount\n2024-03-01,Shop,25.00\n2024-03-02,Refund,-5.00\n";
        var mapping = new ColumnMapping("Date", "Description", "Amount", null, null, null, "yyyy-MM-dd", false,
                true, null);
        List<ParsedRow> rows = CsvStatementParser.parse(csv, mapping, "EUR", 100);
        assertThat(rows).extracting(ParsedRow::type).containsExactly(TxnType.EXPENSE, TxnType.INCOME);
    }

    @Test
    void rejectsMissingColumnsAndOversizedFiles() {
        String csv = "Date,Description,Amount\n2024-03-01,A,-1\n2024-03-02,B,-2\n";
        assertThatThrownBy(() -> CsvStatementParser.parse(csv,
                new ColumnMapping("Datum", "Description", "Amount", null, null, null, "yyyy-MM-dd", false, false, null),
                "EUR", 100)).isInstanceOf(BadRequestException.class).hasMessageContaining("\"Datum\" is not in the file");
        assertThatThrownBy(() -> CsvStatementParser.parse(csv,
                new ColumnMapping("Date", "Description", "Amount", null, null, null, "yyyy-MM-dd", false, false, null),
                "EUR", 1)).isInstanceOf(BadRequestException.class).hasMessageContaining("more than 1 rows");
        assertThatThrownBy(() -> CsvStatementParser.detect("just a header\n"))
                .isInstanceOf(BadRequestException.class);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "-12.50      | false | -12.50",
            "1,234.56    | false | 1234.56",
            "1.234,56    | true  | 1234.56",
            "(12.50)     | false | -12.50",
            "12.50-      | false | -12.50",
            "12.50 DR    | false | -12.50",
            "12.50 CR    | false | 12.50",
            "€ 9,99      | true  | 9.99",
            "+300        | false | 300",
            "$-4.00      | false | -4.00"
    })
    void parsesAmountFormats(String raw, boolean decimalComma, String expected) {
        assertThat(CsvStatementParser.parseAmount(raw, decimalComma)).isEqualByComparingTo(expected);
    }
}
