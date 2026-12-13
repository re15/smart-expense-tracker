package com.expensetracker.transaction;

import com.expensetracker.category.Categorizer;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;

/**
 * Identity of a bank-statement line: date, direction, amount, currency and description (normalised, so
 * case and punctuation changes between exports don't matter). Two genuinely identical purchases on the
 * same day have the same fingerprint; the importer handles that by counting occurrences, not by
 * treating every repeat as a duplicate.
 */
public final class Fingerprints {

    private Fingerprints() {
    }

    public static String of(LocalDate date, TxnType type, BigDecimal amount, String currency, String description) {
        String key = date + "|" + type + "|" + amount.setScale(2, RoundingMode.HALF_EVEN).toPlainString() + "|"
                + currency + "|" + Categorizer.normalize(description);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
