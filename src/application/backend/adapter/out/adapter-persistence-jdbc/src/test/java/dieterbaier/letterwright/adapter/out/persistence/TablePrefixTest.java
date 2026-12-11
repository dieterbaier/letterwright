package dieterbaier.letterwright.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class TablePrefixTest {

    @Test
    void theDefaultIsLw() {
        assertThat(TablePrefix.DEFAULT.value()).isEqualTo("lw_");
        assertThat(TablePrefix.DEFAULT.table("letterhead")).isEqualTo("lw_letterhead");
    }

    @ParameterizedTest
    @ValueSource(strings = {"a", "letters_", "x1", "abcdefghijklmnop"})
    void acceptsLowerCaseLettersDigitsAndUnderscores(String value) {
        assertThat(new TablePrefix(value).value()).isEqualTo(value);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "Lw_", "1lw", "_lw", "lw-", "lw_; DROP TABLE x; --", "abcdefghijklmnopq"})
    void rejectsEverythingThatIsNotASafeIdentifier(String value) {
        assertThatIllegalArgumentException().isThrownBy(() -> new TablePrefix(value))
                .withMessageContaining("table prefix");
    }
}
