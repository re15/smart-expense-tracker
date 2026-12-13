package com.expensetracker.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.expensetracker.budget.BudgetAlertService;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.YearMonth;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class TransactionApiIntegrationTest extends ApiTestSupport {

    @Autowired
    BudgetAlertService alerts;

    private ResultActions create(String token, String body) throws Exception {
        return mvc.perform(post("/api/transactions").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String txn(LocalDate date, String description, String type, String amount, String currency) {
        return "{\"date\":\"" + date + "\",\"description\":\"" + description + "\",\"type\":\"" + type
                + "\",\"amount\":" + amount + (currency == null ? "" : ",\"currency\":\"" + currency + "\"") + "}";
    }

    private long categoryId(String token, String name) throws Exception {
        for (JsonNode c : read(mvc.perform(get("/api/categories").header("Authorization", token)))) {
            if (c.get("name").asText().equals(name)) {
                return c.get("id").asLong();
            }
        }
        throw new AssertionError("no category " + name);
    }

    @Test
    void createAutoCategorisesAndConverts() throws Exception {
        String token = register();
        create(token, txn(LocalDate.of(2024, 5, 3), "NETFLIX.COM", "EXPENSE", "15.99", "USD"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.categoryName").value("Subscriptions"))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.amountBase").value(14.39));
        // Base currency by default; an income rule never lands on an expense
        create(token, txn(LocalDate.of(2024, 5, 3), "Salary refund", "EXPENSE", "10", null))
                .andExpect(jsonPath("$.currency").value("EUR"))
                .andExpect(jsonPath("$.categoryId").doesNotExist());
    }

    @Test
    void validationAndOwnership() throws Exception {
        String alice = register();
        String bob = register();
        create(alice, "{\"date\":\"2024-05-03\",\"description\":\"\",\"type\":\"EXPENSE\",\"amount\":-5}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.description").exists())
                .andExpect(jsonPath("$.errors.amount").value("must be greater than zero"));
        create(alice, txn(LocalDate.of(2024, 5, 3), "Thing", "EXPENSE", "5", "XYZ"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("not supported")));
        long id = read(create(alice, txn(LocalDate.of(2024, 5, 3), "Thing", "EXPENSE", "5", null))).get("id").asLong();
        mvc.perform(get("/api/transactions/" + id).header("Authorization", bob)).andExpect(status().isNotFound());
        mvc.perform(delete("/api/transactions/" + id).header("Authorization", bob)).andExpect(status().isNotFound());
        mvc.perform(get("/api/transactions")).andExpect(status().isUnauthorized());
        // a category of the wrong kind is rejected
        long salary = categoryId(alice, "Salary");
        mvc.perform(put("/api/transactions/" + id).header("Authorization", alice).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2024-05-03\",\"description\":\"Thing\",\"type\":\"EXPENSE\",\"amount\":5,"
                                + "\"categoryId\":" + salary + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("income category")));
    }

    @Test
    void rememberingACategoryCreatesARuleAndAppliesIt() throws Exception {
        String token = register();
        long first = read(create(token, txn(LocalDate.of(2024, 5, 3), "BVG TICKET APP 123", "EXPENSE", "3.20", null)))
                .get("id").asLong();
        create(token, txn(LocalDate.of(2024, 5, 9), "BVG TICKET APP 456", "EXPENSE", "3.20", null));
        create(token, txn(LocalDate.of(2024, 5, 10), "OTHER THING", "EXPENSE", "3.20", null));
        long transport = categoryId(token, "Transport");

        mvc.perform(patch("/api/transactions/" + first + "/category").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":" + transport + ",\"remember\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transaction.categoryName").value("Transport"))
                .andExpect(jsonPath("$.rule.keyword").value("bvg ticket"))
                .andExpect(jsonPath("$.otherTransactionsUpdated").value(1));
        mvc.perform(get("/api/transactions?uncategorized=true").header("Authorization", token))
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].description").value("OTHER THING"));
        // and future ones are categorised automatically
        create(token, txn(LocalDate.of(2024, 5, 11), "BVG TICKET APP 789", "EXPENSE", "3.20", null))
                .andExpect(jsonPath("$.categoryName").value("Transport"));
    }

    @Test
    void filtersTotalsBulkAndDuplicates() throws Exception {
        String token = register();
        LocalDate d = LocalDate.of(2024, 6, 10);
        long a = read(create(token, txn(d, "REWE MARKT 0815", "EXPENSE", "63.40", null))).get("id").asLong();
        long b = read(create(token, txn(d, "REWE MARKT 0815", "EXPENSE", "63.40", null))).get("id").asLong();
        create(token, txn(d.plusDays(1), "PAYROLL ACME", "INCOME", "1000", null));
        create(token, txn(d.plusMonths(1), "LIDL", "EXPENSE", "20", null));

        mvc.perform(get("/api/transactions?from=2024-06-01&to=2024-06-30").header("Authorization", token))
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.totalIncome").value(1000.0))
                .andExpect(jsonPath("$.totalExpense").value(126.8));
        mvc.perform(get("/api/transactions?type=INCOME").header("Authorization", token))
                .andExpect(jsonPath("$.totalItems").value(1));

        JsonNode groups = read(mvc.perform(get("/api/transactions/duplicates").header("Authorization", token)));
        assertThat(groups).hasSize(1);
        assertThat(groups.get(0).get("reason").asText()).isEqualTo("Same date, amount and description");
        mvc.perform(post("/api/transactions/duplicates/dismiss").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[" + a + "," + b + "]}"));
        mvc.perform(get("/api/transactions/duplicates").header("Authorization", token)).andExpect(jsonPath("$.length()").value(0));

        long shopping = categoryId(token, "Shopping");
        mvc.perform(post("/api/transactions/bulk").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[" + a + "," + b + "],\"action\":\"CATEGORIZE\",\"categoryId\":" + shopping + "}"))
                .andExpect(jsonPath("$.affected").value(2));
        mvc.perform(post("/api/transactions/bulk").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[" + b + "],\"action\":\"DELETE\"}"))
                .andExpect(jsonPath("$.affected").value(1));
        mvc.perform(get("/api/transactions").header("Authorization", token)).andExpect(jsonPath("$.totalItems").value(3));
    }

    @Test
    void reportsAggregateInBaseCurrency() throws Exception {
        String token = register();
        LocalDate d = LocalDate.of(2024, 4, 15);
        create(token, txn(d, "PAYROLL ACME", "INCOME", "2000", null));
        create(token, txn(d, "LIDL", "EXPENSE", "100", null));
        create(token, txn(d, "TESCO", "EXPENSE", "50", "GBP"));   // = 60 EUR
        create(token, txn(d.minusMonths(1), "LIDL", "EXPENSE", "80", null));

        mvc.perform(get("/api/reports/summary?month=2024-04").header("Authorization", token))
                .andExpect(jsonPath("$.income").value(2000.0))
                .andExpect(jsonPath("$.expense").value(160.0))
                .andExpect(jsonPath("$.net").value(1840.0))
                .andExpect(jsonPath("$.savingsRate").value(92.0))
                .andExpect(jsonPath("$.previousExpense").value(80.0));
        mvc.perform(get("/api/reports/categories?month=2024-04").header("Authorization", token))
                .andExpect(jsonPath("$[0].name").value("Groceries"))
                .andExpect(jsonPath("$[0].total").value(160.0))
                .andExpect(jsonPath("$[0].share").value(100.0))
                .andExpect(jsonPath("$[0].previousTotal").value(80.0));
        mvc.perform(get("/api/reports/monthly?end=2024-04&months=3").header("Authorization", token))
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].expense").value(0))
                .andExpect(jsonPath("$[1].expense").value(80.0))
                .andExpect(jsonPath("$[2].income").value(2000.0));
    }

    @Test
    void budgetAlertsFireOncePerThreshold() throws Exception {
        String token = register();
        long groceries = categoryId(token, "Groceries");
        mvc.perform(post("/api/budgets").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":" + groceries + ",\"monthlyLimit\":100}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/budgets").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"categoryId\":" + groceries + ",\"monthlyLimit\":50}"))
                .andExpect(status().isConflict());
        long userId = read(mvc.perform(get("/api/auth/me").header("Authorization", token))).get("id").asLong();
        LocalDate today = LocalDate.now();

        create(token, txn(today, "LIDL", "EXPENSE", "85", null));
        // the async listener records the 80% alert right after the commit
        awaitAlerts(token, 1);
        assertThat(alerts.evaluate(userId)).isEmpty();            // idempotent: never recorded twice
        create(token, txn(today, "ALDI", "EXPENSE", "30", null)); // 115%
        JsonNode both = awaitAlerts(token, 2);
        assertThat(both.get("alerts").findValuesAsText("threshold")).containsExactlyInAnyOrder("80", "100");
        assertThat(alerts.evaluate(userId)).isEmpty();

        mvc.perform(get("/api/budgets?month=" + YearMonth.now()).header("Authorization", token))
                .andExpect(jsonPath("$.budgets[0].level").value("OVER"))
                .andExpect(jsonPath("$.budgets[0].spent").value(115.0));
        mvc.perform(get("/api/alerts").header("Authorization", token))
                .andExpect(jsonPath("$.unread").value(2))
                .andExpect(jsonPath("$.alerts[0].budgetName").value("Groceries"));
        mvc.perform(post("/api/alerts/read").header("Authorization", token)).andExpect(status().isNoContent());
        mvc.perform(get("/api/alerts").header("Authorization", token)).andExpect(jsonPath("$.unread").value(0));
    }

    private JsonNode awaitAlerts(String token, int count) throws Exception {
        for (int i = 0; i < 50; i++) {
            JsonNode body = read(mvc.perform(get("/api/alerts").header("Authorization", token)));
            if (body.get("alerts").size() >= count) {
                return body;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("expected " + count + " alerts");
    }

    @Test
    void exportEscapesSpreadsheetFormulas() throws Exception {
        String token = register();
        create(token, txn(LocalDate.of(2024, 5, 3), "=HYPERLINK(\\\"http://x\\\")", "EXPENSE", "5", null));
        mvc.perform(get("/api/transactions/export").header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("date,description,type,amount")))
                .andExpect(content().string(containsString("'=HYPERLINK")));
    }

    @Test
    void changingBaseCurrencyReconvertsHistory() throws Exception {
        String token = register();
        create(token, txn(LocalDate.of(2024, 5, 3), "Thing", "EXPENSE", "100", null));   // EUR
        mvc.perform(patch("/api/auth/me").header("Authorization", token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseCurrency\":\"usd\"}"))
                .andExpect(jsonPath("$.baseCurrency").value("USD"));
        mvc.perform(get("/api/transactions").header("Authorization", token))
                .andExpect(jsonPath("$.items[0].amountBase").value(110.0));              // EUR→USD at 1.1
    }
}
