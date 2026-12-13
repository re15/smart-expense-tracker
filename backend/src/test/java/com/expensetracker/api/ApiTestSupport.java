package com.expensetracker.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.expensetracker.PostgresTestBase;
import com.expensetracker.fx.FxClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Real database, real HTTP layer; only the exchange-rate API is faked (USD→EUR = 0.9, GBP→EUR = 1.2). */
@AutoConfigureMockMvc
abstract class ApiTestSupport extends PostgresTestBase {

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @MockitoBean
    FxClient fxClient;

    @BeforeEach
    void fakeRates() {
        lenient().when(fxClient.currencies()).thenReturn(new TreeMap<>(Map.of("EUR", "Euro", "USD", "US Dollar",
                "GBP", "British Pound")));
        lenient().when(fxClient.timeSeries(eq("USD"), eq("EUR"), any(), any())).thenAnswer(inv -> flat(inv.getArgument(2),
                inv.getArgument(3), "0.9"));
        lenient().when(fxClient.timeSeries(eq("GBP"), eq("EUR"), any(), any())).thenAnswer(inv -> flat(inv.getArgument(2),
                inv.getArgument(3), "1.2"));
        lenient().when(fxClient.timeSeries(eq("EUR"), anyString(), any(), any())).thenAnswer(inv -> flat(inv.getArgument(2),
                inv.getArgument(3), "1.1"));
    }

    private static Map<LocalDate, BigDecimal> flat(LocalDate start, LocalDate end, String rate) {
        Map<LocalDate, BigDecimal> out = new TreeMap<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            out.put(d, new BigDecimal(rate));
        }
        return out;
    }

    String register() throws Exception {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        String body = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"password123\",\"displayName\":\"Test\","
                                + "\"baseCurrency\":\"EUR\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(body).get("token").asText();
    }

    JsonNode read(org.springframework.test.web.servlet.ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
