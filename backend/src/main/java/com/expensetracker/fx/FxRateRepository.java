package com.expensetracker.fx;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class FxRateRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public FxRateRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Map<LocalDate, BigDecimal> find(String base, String quote, LocalDate from, LocalDate to) {
        Map<LocalDate, BigDecimal> out = new HashMap<>();
        jdbc.query("SELECT rate_date, rate FROM fx_rates WHERE base = :base AND quote = :quote "
                        + "AND rate_date BETWEEN :from AND :to",
                new MapSqlParameterSource("base", base).addValue("quote", quote)
                        .addValue("from", Date.valueOf(from)).addValue("to", Date.valueOf(to)),
                rs -> {
                    out.put(rs.getDate("rate_date").toLocalDate(), rs.getBigDecimal("rate"));
                });
        return out;
    }

    public void saveAll(String base, String quote, Map<LocalDate, BigDecimal> rates) {
        List<MapSqlParameterSource> rows = rates.entrySet().stream()
                .map(e -> new MapSqlParameterSource("base", base).addValue("quote", quote)
                        .addValue("date", Date.valueOf(e.getKey())).addValue("rate", e.getValue()))
                .toList();
        if (!rows.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO fx_rates (rate_date, base, quote, rate) VALUES (:date, :base, :quote, :rate) "
                    + "ON CONFLICT DO NOTHING", rows.toArray(MapSqlParameterSource[]::new));
        }
    }
}
