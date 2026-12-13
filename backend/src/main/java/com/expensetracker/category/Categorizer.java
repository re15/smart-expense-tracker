package com.expensetracker.category;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Rule-based categorisation. Pure and stateless so it can be unit-tested and reused for a whole CSV
 * import with one rule lookup.
 *
 * <p>A rule matches when its keyword appears in the normalised description as whole words, so the rule
 * "bp" (fuel) does not match "bpay". When several rules match, the longest keyword wins because it
 * is the most specific: "amazon prime" beats "amazon".
 */
public final class Categorizer {

    /** Bank-statement noise that says nothing about the merchant. */
    private static final Set<String> NOISE = Set.of(
            "card", "payment", "purchase", "pos", "debit", "credit", "contactless", "visa", "mastercard",
            "transaction", "ref", "reference", "online", "direct", "dd", "so", "fpi", "tfr", "transfer", "to",
            "from", "the", "www", "com", "ltd", "inc", "gmbh", "plc", "llc", "co", "uk", "eu", "intl", "sepa",
            "nl", "de", "fr", "es", "it", "ie", "bv", "sa", "ab", "as", "on", "at", "via", "paypal", "sq", "sumup");

    public record Rule(Long categoryId, String keyword) {
    }

    private final List<Rule> rules;

    public Categorizer(List<Rule> rules) {
        this.rules = rules.stream()
                .filter(r -> r.keyword() != null && !r.keyword().isBlank())
                .sorted(Comparator.comparingInt((Rule r) -> r.keyword().length()).reversed()
                        .thenComparing(Rule::keyword))
                .toList();
    }

    public Optional<Rule> match(String description) {
        String text = " " + normalize(description) + " ";
        return rules.stream().filter(r -> text.contains(" " + r.keyword() + " ")).findFirst();
    }

    public Optional<Long> categorize(String description) {
        return match(description).map(Rule::categoryId);
    }

    /** Lower case, accents removed, anything that is not a letter or digit becomes a single space. */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return Normalizer.normalize(text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .trim();
    }

    /**
     * Best-guess merchant keyword for "remember this category": the first one or two meaningful words,
     * skipping noise and anything containing digits (card numbers, references, dates).
     * "CARD PAYMENT TO TESCO STORES 3051 ON 12/03" becomes "tesco stores".
     */
    public static String suggestKeyword(String description) {
        String[] tokens = normalize(description).split(" ");
        for (int i = 0; i < tokens.length; i++) {
            if (!meaningful(tokens[i])) {
                continue;
            }
            // A second word only if it directly follows (a store/brand name), never across a number:
            // "TESCO STORES" stays together, "STARBUCKS 1234 BERLIN" becomes just "starbucks".
            if (i + 1 < tokens.length && meaningful(tokens[i + 1]) && tokens[i + 1].length() >= 3) {
                return tokens[i] + " " + tokens[i + 1];
            }
            return tokens[i];
        }
        return "";
    }

    private static boolean meaningful(String word) {
        return word.length() > 1 && !NOISE.contains(word) && !word.matches(".*\\d.*");
    }

}
