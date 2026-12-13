package com.expensetracker.fx;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Validated
@Tag(name = "Currency")
public class CurrencyController {

    private final FxService fx;

    public CurrencyController(FxService fx) {
        this.fx = fx;
    }

    public record Conversion(BigDecimal amount, String from, String to, LocalDate date, BigDecimal rate,
            BigDecimal converted) {
    }

    @GetMapping("/currencies")
    @Operation(summary = "Supported currencies (cached for 24 hours)")
    public Map<String, String> currencies() {
        return fx.currencies();
    }

    @GetMapping("/fx/convert")
    @Operation(summary = "Convert an amount at the ECB rate of a given date (default today)")
    public Conversion convert(@RequestParam @DecimalMin("0.01") BigDecimal amount, @RequestParam String from,
            @RequestParam String to,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        String f = fx.requireSupported(from);
        String t = fx.requireSupported(to);
        LocalDate d = date == null ? LocalDate.now() : date;
        BigDecimal rate = fx.rate(f, t, d);
        return new Conversion(amount, f, t, d, rate, FxService.convert(amount, rate));
    }
}
