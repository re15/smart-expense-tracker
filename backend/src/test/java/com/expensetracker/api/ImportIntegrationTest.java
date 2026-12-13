package com.expensetracker.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.expensetracker.common.ExternalServiceException;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

class ImportIntegrationTest extends ApiTestSupport {

    private static final String STATEMENT = """
            Date,Description,Amount,Currency
            2024-03-01,PAYROLL ACME SALARY,+3000.00,EUR
            2024-03-02,LIDL DIENSTLEISTUNG,-45.10,EUR
            2024-03-02,STARBUCKS 1234,-4.50,EUR
            2024-03-02,STARBUCKS 1234,-4.50,EUR
            2024-03-03,GITHUB INC,-10.00,USD
            2024-03-04,MYSTERY SHOP 42,-12.00,EUR
            2024-03-05,NOT A DATE ROW,-1.00,EUR
            2024-03-06,BOOKING.COM HOTEL,-100.00,GBP
            """;

    private static final String MAPPING = """
            {"dateColumn":"Date","descriptionColumn":"Description","amountColumn":"Amount",
             "currencyColumn":"Currency","dateFormat":"yyyy-MM-dd","decimalComma":false,"positiveIsExpense":false}""";

    private ResultActions upload(String token, String csv, boolean dryRun) throws Exception {
        return mvc.perform(multipart("/api/imports" + (dryRun ? "?dryRun=true" : ""))
                .file(new MockMultipartFile("file", "march.csv", "text/csv", csv.getBytes(StandardCharsets.UTF_8)))
                .file(new MockMultipartFile("mapping", "", MediaType.APPLICATION_JSON_VALUE,
                        MAPPING.getBytes(StandardCharsets.UTF_8)))
                .header("Authorization", token));
    }

    @Test
    void importsCategorisesConvertsAndReportsRowErrors() throws Exception {
        String token = register();
        String csv = STATEMENT.replace("2024-03-05,NOT A DATE ROW", "05/03/2024,NOT A DATE ROW")
                + "2024-02-11,GITHUB INC,-10.00,USD\n2024-02-20,GITHUB INC,-10.00,USD\n";
        JsonNode result = read(upload(token, csv, false).andExpect(status().isOk()));

        assertThat(result.get("totalRows").asInt()).isEqualTo(10);
        assertThat(result.get("imported").asInt()).isEqualTo(9);   // both coffees kept
        assertThat(result.get("duplicates").asInt()).isZero();
        assertThat(result.get("failed").asInt()).isEqualTo(1);
        assertThat(result.get("errors").get(0).get("row").asInt()).isEqualTo(8);
        assertThat(result.get("categorized").asInt()).isEqualTo(8); // all but MYSTERY SHOP
        assertThat(result.get("byCurrency").get("USD").asInt()).isEqualTo(3);

        JsonNode list = read(mvc.perform(get("/api/transactions?q=github&from=2024-03-01").header("Authorization", token)));
        JsonNode github = list.get("items").get(0);
        assertThat(github.get("amount").decimalValue()).isEqualByComparingTo("10.00");
        assertThat(github.get("amountBase").decimalValue()).isEqualByComparingTo("9.00"); // USD at 0.9
        assertThat(github.get("categoryName").asText()).isEqualTo("Subscriptions");

        JsonNode hotel = read(mvc.perform(get("/api/transactions?q=hotel").header("Authorization", token)))
                .get("items").get(0);
        assertThat(hotel.get("amountBase").decimalValue()).isEqualByComparingTo("120.00"); // GBP at 1.2
        assertThat(hotel.get("categoryName").asText()).isEqualTo("Travel");

        // At most one exchange-rate request per foreign currency, not one per row (rates already
        // stored by earlier tests mean no request at all)
        verify(fxClient, atMost(1)).timeSeries(eq("USD"), eq("EUR"), any(), any());
        verify(fxClient, atMost(1)).timeSeries(eq("GBP"), eq("EUR"), any(), any());
    }

    @Test
    void reimportingTheSameStatementAddsNothing() throws Exception {
        String token = register();
        upload(token, STATEMENT, false).andExpect(jsonPath("$.imported").value(8));
        upload(token, STATEMENT, false)
                .andExpect(jsonPath("$.imported").value(0))
                .andExpect(jsonPath("$.duplicates").value(8));

        // A longer statement that overlaps: only the genuinely new rows (incl. a third coffee) are added
        String extended = STATEMENT + "2024-03-02,STARBUCKS 1234,-4.50,EUR\n2024-03-07,NEW SHOP,-8.00,EUR\n";
        upload(token, extended, false)
                .andExpect(jsonPath("$.imported").value(2))
                .andExpect(jsonPath("$.duplicates").value(8));
        mvc.perform(get("/api/transactions").header("Authorization", token))
                .andExpect(jsonPath("$.totalItems").value(10));
    }

    @Test
    void dryRunSavesNothingAndUndoRemovesTheImport() throws Exception {
        String token = register();
        upload(token, STATEMENT, true)
                .andExpect(jsonPath("$.dryRun").value(true))
                .andExpect(jsonPath("$.imported").value(8))
                .andExpect(jsonPath("$.batchId").doesNotExist());
        mvc.perform(get("/api/transactions").header("Authorization", token)).andExpect(jsonPath("$.totalItems").value(0));

        long batchId = read(upload(token, STATEMENT, false)).get("batchId").asLong();
        mvc.perform(get("/api/imports").header("Authorization", token))
                .andExpect(jsonPath("$[0].fileName").value("march.csv"))
                .andExpect(jsonPath("$[0].imported").value(8));
        mvc.perform(delete("/api/imports/" + batchId).header("Authorization", token)).andExpect(status().isNoContent());
        mvc.perform(get("/api/transactions").header("Authorization", token)).andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void exchangeRateOutageOnlyFailsThatCurrencysRows() throws Exception {
        when(fxClient.timeSeries(eq("USD"), eq("EUR"), any(), any()))
                .thenThrow(new ExternalServiceException("Exchange rates are temporarily unavailable"));
        String token = register();
        // a date no other test uses, so the rate can't already be stored
        upload(token, STATEMENT.replace("2024-03-03,GITHUB", "2019-07-03,GITHUB"), false)
                .andExpect(jsonPath("$.imported").value(7))
                .andExpect(jsonPath("$.failed").value(1))
                .andExpect(jsonPath("$.errors[0].message").value(org.hamcrest.Matchers.containsString("USD")));
    }

    @Test
    void previewSuggestsMapping() throws Exception {
        String token = register();
        mvc.perform(multipart("/api/imports/preview")
                        .file(new MockMultipartFile("file", "x.csv", "text/csv", STATEMENT.getBytes(StandardCharsets.UTF_8)))
                        .header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(8))
                .andExpect(jsonPath("$.suggested.dateFormat").value("yyyy-MM-dd"))
                .andExpect(jsonPath("$.suggested.amountColumn").value("Amount"))
                .andExpect(jsonPath("$.suggested.currencyColumn").value("Currency"));
    }
}
