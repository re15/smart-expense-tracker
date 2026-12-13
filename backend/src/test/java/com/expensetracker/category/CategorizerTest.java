package com.expensetracker.category;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CategorizerTest {

    private final Categorizer categorizer = new Categorizer(List.of(
            new Categorizer.Rule(1L, "amazon"),
            new Categorizer.Rule(2L, "amazon prime"),
            new Categorizer.Rule(3L, "bp"),
            new Categorizer.Rule(4L, "uber"),
            new Categorizer.Rule(5L, "uber eats")));

    @Test
    void longestMatchingKeywordWins() {
        assertThat(categorizer.categorize("AMAZON PRIME*2K4 MEMBERSHIP")).contains(2L);
        assertThat(categorizer.categorize("AMAZON EU MARKETPLACE")).contains(1L);
        assertThat(categorizer.categorize("UBER EATS ORDER 123")).contains(5L);
        assertThat(categorizer.categorize("UBER *TRIP HELP.UBER.COM")).contains(4L);
    }

    @Test
    void matchesWholeWordsOnly() {
        assertThat(categorizer.categorize("BP 0412 FUEL")).contains(3L);
        assertThat(categorizer.categorize("BPAY BILL PAYMENT")).isEmpty();
        assertThat(categorizer.categorize("SUBURBAN TRAINS")).isEmpty();
    }

    @Test
    void ignoresCaseAccentsAndPunctuation() {
        assertThat(Categorizer.normalize("Café-Einstein  (Berlin)")).isEqualTo("cafe einstein berlin");
        assertThat(categorizer.categorize("amazon.de*AB12")).contains(1L);
    }

    @Test
    void noRulesMeansNoCategory() {
        assertThat(new Categorizer(List.of()).categorize("anything")).isEmpty();
        assertThat(categorizer.categorize(null)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "CARD PAYMENT TO TESCO STORES 3051 ON 12/03 | tesco stores",
            "UBER *TRIP HELP.UBER.COM                    | uber trip",
            "SEPA DD LANDLORD RENT FLAT 4B               | landlord rent",
            "NETFLIX.COM                                 | netflix",
            "POS 4421 STARBUCKS 1234 BERLIN              | starbucks",
            "12345 6789                                  | ''"
    })
    void suggestsMerchantKeyword(String description, String expected) {
        assertThat(Categorizer.suggestKeyword(description)).isEqualTo(expected);
    }
}
