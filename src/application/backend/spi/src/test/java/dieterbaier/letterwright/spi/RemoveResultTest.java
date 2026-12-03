package dieterbaier.letterwright.spi;

import static dieterbaier.letterwright.spi.Checks.rejects;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class RemoveResultTest {

    @Test
    void removeResultsAreValues() {
        assertThat(RemoveResult.removed()).isEqualTo(new RemoveResult.Removed());
        assertThat(RemoveResult.notRemoved("Retention lock until 2036"))
                .isEqualTo(new RemoveResult.NotRemoved("Retention lock until 2036"));
        assertThat(RemoveResult.missing()).isEqualTo(new RemoveResult.Missing());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " "})
    void keepingThePdfNeedsAReason(String reason) {
        rejects(() -> RemoveResult.notRemoved(reason), "The reason for keeping the PDF");
    }
}
