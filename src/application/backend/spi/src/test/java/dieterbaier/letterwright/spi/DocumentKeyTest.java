package dieterbaier.letterwright.spi;

import static dieterbaier.letterwright.spi.Checks.rejects;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class DocumentKeyTest {

    @Test
    void keepsTheKeyAsGiven() {
        assertThat(new DocumentKey(" dms/4711 ").value()).isEqualTo(" dms/4711 ");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " "})
    void rejectsAMissingOrBlankKey(String value) {
        rejects(() -> new DocumentKey(value), "The document key");
    }
}
