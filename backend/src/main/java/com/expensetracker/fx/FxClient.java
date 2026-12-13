package com.expensetracker.fx;

import com.expensetracker.common.ExternalServiceException;
import com.expensetracker.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Frankfurter (https://frankfurter.dev): free, keyless, European Central Bank reference rates for
 * about 30 currencies, published on working days. One retry on server errors and timeouts; client
 * errors are not retried.
 */
@Component
public class FxClient {

    private static final Logger log = LoggerFactory.getLogger(FxClient.class);

    private final RestClient http;

    @Autowired
    public FxClient(AppProperties properties) {
        this(properties.fx().baseUrl(), Duration.ofSeconds(properties.fx().timeoutSeconds()));
    }

    public FxClient(String baseUrl, Duration timeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(timeout).build());
        factory.setReadTimeout(timeout);
        this.http = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("Accept", "application/json")
                .build();
    }

    /** Rates for 1 {@code base} in {@code quote}, per published day between start and end (inclusive). */
    public Map<LocalDate, BigDecimal> timeSeries(String base, String quote, LocalDate start, LocalDate end) {
        JsonNode body = call("/v1/{start}..{end}?base={base}&symbols={quote}", start, end, base, quote);
        JsonNode rates = body.path("rates");
        if (!rates.isObject()) {
            throw new ExternalServiceException("The exchange-rate service returned an invalid response");
        }
        Map<LocalDate, BigDecimal> out = new TreeMap<>();
        rates.properties().forEach(day -> {
            JsonNode value = day.getValue().path(quote);
            if (value.isNumber()) {
                out.put(LocalDate.parse(day.getKey()), value.decimalValue());
            }
        });
        return out;
    }

    /** Supported currency codes and names. */
    public Map<String, String> currencies() {
        JsonNode body = call("/v1/currencies");
        Map<String, String> out = new TreeMap<>();
        body.properties().forEach(e -> out.put(e.getKey(), e.getValue().asText()));
        if (out.isEmpty()) {
            throw new ExternalServiceException("The exchange-rate service returned no currencies");
        }
        return out;
    }

    private JsonNode call(String uri, Object... vars) {
        for (int attempt = 1; ; attempt++) {
            try {
                JsonNode body = http.get().uri(uri, vars).retrieve().body(JsonNode.class);
                if (body == null) {
                    throw new ExternalServiceException("The exchange-rate service returned an empty response");
                }
                return body;
            } catch (HttpClientErrorException ex) {
                // 4xx is our problem (unknown currency, bad date): retrying won't help.
                throw new ExternalServiceException("The exchange-rate service rejected the request ("
                        + ex.getStatusCode().value() + ")", ex);
            } catch (RestClientResponseException | org.springframework.web.client.ResourceAccessException ex) {
                if (attempt >= 2) {
                    throw new ExternalServiceException("Exchange rates are temporarily unavailable. Please try again.", ex);
                }
                log.warn("Exchange-rate call failed (attempt {}): {}", attempt, ex.getMessage());
                sleep(400);
            } catch (RestClientException ex) {
                // e.g. HTML error page or invalid JSON with a 200 status
                throw new ExternalServiceException("The exchange-rate service returned an invalid response", ex);
            }
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
