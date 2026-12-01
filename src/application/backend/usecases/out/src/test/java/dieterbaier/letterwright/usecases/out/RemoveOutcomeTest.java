package dieterbaier.letterwright.usecases.out;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class RemoveOutcomeTest {

    @Test
    void everyOutcomeIsDistinguishable() {
        assertThat(Stream.of(new RemoveOutcome.Removed(), new RemoveOutcome.NotRemoved("Retention lock"),
                new RemoveOutcome.Missing())
                .map(outcome -> switch (outcome) {
                    case RemoveOutcome.Removed removed -> "removed";
                    case RemoveOutcome.NotRemoved notRemoved -> "not removed";
                    case RemoveOutcome.Missing missing -> "missing";
                })).containsExactly("removed", "not removed", "missing");
    }

    @Test
    void aRefusalNamesItsReason() {
        assertThat(new RemoveOutcome.NotRemoved("Retention lock").reason()).isEqualTo("Retention lock");
        assertThatThrownBy(() -> new RemoveOutcome.NotRemoved(" ")).hasMessageContaining("reason");
    }
}
