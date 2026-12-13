package com.expensetracker.fx;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.expensetracker.common.ExternalServiceException;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FxClientTest {

    private MockWebServer server;
    private FxClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        client = new FxClient(server.url("/").toString(), Duration.ofSeconds(1));
    }

    @AfterEach
    void tearDown() throws IOException {
        server.shutdown();
    }

    private static MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }

    @Test
    void parsesTimeSeries() throws InterruptedException {
        server.enqueue(json("""
                {"amount":1.0,"base":"USD","start_date":"2024-03-01","end_date":"2024-03-05",
                 "rates":{"2024-03-01":{"EUR":0.92341},"2024-03-04":{"EUR":0.92001}}}"""));
        Map<LocalDate, BigDecimal> rates = client.timeSeries("USD", "EUR", LocalDate.of(2024, 3, 1),
                LocalDate.of(2024, 3, 5));
        assertThat(rates).containsOnlyKeys(LocalDate.of(2024, 3, 1), LocalDate.of(2024, 3, 4));
        assertThat(rates.get(LocalDate.of(2024, 3, 4))).isEqualByComparingTo("0.92001");
        RecordedRequest request = server.takeRequest();
        assertThat(request.getPath()).isEqualTo("/v1/2024-03-01..2024-03-05?base=USD&symbols=EUR");
    }

    @Test
    void retriesOnceOnServerError() {
        server.enqueue(new MockResponse().setResponseCode(502));
        server.enqueue(json("{\"rates\":{\"2024-03-01\":{\"EUR\":0.9}}}"));
        assertThat(client.timeSeries("USD", "EUR", LocalDate.of(2024, 3, 1), LocalDate.of(2024, 3, 1))).hasSize(1);
        assertThat(server.getRequestCount()).isEqualTo(2);
    }

    @Test
    void givesUpAfterTwoFailures() {
        server.enqueue(new MockResponse().setResponseCode(503));
        server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
        assertThatThrownBy(() -> client.currencies())
                .isInstanceOf(ExternalServiceException.class)
                .hasMessageContaining("temporarily unavailable");
    }

    @Test
    void doesNotRetryClientErrors() {
        server.enqueue(new MockResponse().setResponseCode(404).setBody("{\"message\":\"not found\"}"));
        assertThatThrownBy(() -> client.timeSeries("XXX", "EUR", LocalDate.of(2024, 3, 1), LocalDate.of(2024, 3, 1)))
                .isInstanceOf(ExternalServiceException.class).hasMessageContaining("404");
        assertThat(server.getRequestCount()).isEqualTo(1);
    }

    @Test
    void rejectsInvalidResponses() {
        server.enqueue(new MockResponse().setHeader("Content-Type", "text/html").setBody("<html>maintenance</html>"));
        assertThatThrownBy(() -> client.timeSeries("USD", "EUR", LocalDate.of(2024, 3, 1), LocalDate.of(2024, 3, 1)))
                .isInstanceOf(ExternalServiceException.class).hasMessageContaining("invalid response");
        server.enqueue(json("{\"unexpected\":true}"));
        assertThatThrownBy(() -> client.timeSeries("USD", "EUR", LocalDate.of(2024, 3, 1), LocalDate.of(2024, 3, 1)))
                .isInstanceOf(ExternalServiceException.class).hasMessageContaining("invalid response");
    }

    @Test
    void carryForwardFillsWeekendsAndHolidays() {
        Map<LocalDate, BigDecimal> daily = FxService.carryForward(Map.of(
                        LocalDate.of(2024, 3, 1), new BigDecimal("0.90"),   // Friday
                        LocalDate.of(2024, 3, 4), new BigDecimal("0.91")),  // Monday
                LocalDate.of(2024, 2, 29), LocalDate.of(2024, 3, 5));
        assertThat(daily).doesNotContainKey(LocalDate.of(2024, 2, 29)); // nothing published before it
        assertThat(daily.get(LocalDate.of(2024, 3, 2))).isEqualByComparingTo("0.90");
        assertThat(daily.get(LocalDate.of(2024, 3, 3))).isEqualByComparingTo("0.90");
        assertThat(daily.get(LocalDate.of(2024, 3, 5))).isEqualByComparingTo("0.91");
        assertThat(FxService.convert(new BigDecimal("10.00"), new BigDecimal("0.92345"))).isEqualByComparingTo("9.23");
    }
}
