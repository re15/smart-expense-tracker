package com.expensetracker.fx;

import com.expensetracker.common.BadRequestException;
import com.expensetracker.common.ExternalServiceException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

/**
 * Converts amounts at the rate of the transaction's own date (not today's rate), so a report for March
 * doesn't change when the euro moves in June.
 *
 * <p>Rates are stored per calendar day. The ECB publishes nothing on weekends and holidays, so those
 * days take the last published rate ("carry forward"), the usual accounting convention. Past days are
 * stored permanently; today's rate is not stored because it may not be published yet.
 */
@Service
public class FxService {

    private static final Logger log = LoggerFactory.getLogger(FxService.class);

    /** Used only if the currencies endpoint is unreachable, so sign-up and validation keep working. */
    private static final Set<String> FALLBACK_CURRENCIES = Set.of("AUD", "BRL", "CAD", "CHF", "CNY", "CZK", "DKK",
            "EUR", "GBP", "HKD", "HUF", "IDR", "ILS", "INR", "ISK", "JPY", "KRW", "MXN", "MYR", "NOK", "NZD", "PHP",
            "PLN", "RON", "SEK", "SGD", "THB", "TRY", "USD", "ZAR");
    /** Enough to reach back past the longest run of ECB non-publishing days. */
    private static final int LOOKBACK_DAYS = 7;

    private final FxClient client;
    private final FxRateRepository repository;
    private final Clock clock;
    private FxService self;

    @Autowired
    public FxService(FxClient client, FxRateRepository repository) {
        this(client, repository, Clock.systemUTC());
    }

    FxService(FxClient client, FxRateRepository repository, Clock clock) {
        this.client = client;
        this.repository = repository;
        this.clock = clock;
    }

    @Autowired
    void setSelf(@Lazy FxService self) {
        this.self = self;
    }

    @Cacheable("currencies")
    public Map<String, String> currencies() {
        try {
            return client.currencies();
        } catch (ExternalServiceException ex) {
            log.warn("Currency list unavailable, using the built-in list: {}", ex.getMessage());
            Map<String, String> fallback = new TreeMap<>();
            FALLBACK_CURRENCIES.forEach(c -> fallback.put(c, c));
            return fallback;
        }
    }

    public String requireSupported(String code) {
        String upper = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        Map<String, String> supported = self != null ? self.currencies() : currencies();
        if (!supported.containsKey(upper)) {
            throw new BadRequestException("Currency \"" + code + "\" is not supported. Supported: "
                    + String.join(", ", supported.keySet()));
        }
        return upper;
    }

    public BigDecimal rate(String from, String to, LocalDate date) {
        return rates(from, to, Set.of(date)).get(date);
    }

    /**
     * Rate for each requested date. Hits the API at most once per call however many dates are asked
     * for: one time-series request covers the whole missing range.
     */
    public Map<LocalDate, BigDecimal> rates(String from, String to, Collection<LocalDate> dates) {
        Map<LocalDate, BigDecimal> result = new HashMap<>();
        if (dates.isEmpty()) {
            return result;
        }
        if (from.equals(to)) {
            dates.forEach(d -> result.put(d, BigDecimal.ONE));
            return result;
        }
        LocalDate today = LocalDate.now(clock);
        TreeSet<LocalDate> wanted = new TreeSet<>();
        dates.forEach(d -> wanted.add(d.isAfter(today) ? today : d));

        Map<LocalDate, BigDecimal> stored = repository.find(from, to, wanted.first(), wanted.last());
        TreeSet<LocalDate> missing = new TreeSet<>();
        for (LocalDate d : wanted) {
            if (stored.containsKey(d)) {
                result.put(d, stored.get(d));
            } else {
                missing.add(d);
            }
        }
        if (!missing.isEmpty()) {
            LocalDate start = missing.first().minusDays(LOOKBACK_DAYS);
            LocalDate end = missing.last();
            Map<LocalDate, BigDecimal> published = client.timeSeries(from, to, start, end);
            Map<LocalDate, BigDecimal> daily = carryForward(published, start, end);
            Map<LocalDate, BigDecimal> toStore = new HashMap<>();
            daily.forEach((day, rate) -> {
                if (day.isBefore(today)) {
                    toStore.put(day, rate);
                }
            });
            repository.saveAll(from, to, toStore);
            log.info("Fetched {} {}->{} rates for {}..{}", published.size(), from, to, start, end);
            for (LocalDate d : missing) {
                BigDecimal rate = daily.get(d);
                if (rate == null) {
                    throw new BadRequestException("No exchange rate from " + from + " to " + to + " is available for " + d);
                }
                result.put(d, rate);
            }
        }
        // map clamped future dates back to what the caller asked for
        for (LocalDate d : dates) {
            result.putIfAbsent(d, result.get(d.isAfter(today) ? today : d));
        }
        return result;
    }

    /** Fills every calendar day from start to end with the most recent published rate on or before it. */
    static Map<LocalDate, BigDecimal> carryForward(Map<LocalDate, BigDecimal> published, LocalDate start, LocalDate end) {
        TreeMap<LocalDate, BigDecimal> sorted = new TreeMap<>(published);
        Map<LocalDate, BigDecimal> out = new TreeMap<>();
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            Map.Entry<LocalDate, BigDecimal> last = sorted.floorEntry(d);
            if (last != null) {
                out.put(d, last.getValue());
            }
        }
        return out;
    }

    public static BigDecimal convert(BigDecimal amount, BigDecimal rate) {
        return amount.multiply(rate).setScale(2, RoundingMode.HALF_EVEN);
    }
}
