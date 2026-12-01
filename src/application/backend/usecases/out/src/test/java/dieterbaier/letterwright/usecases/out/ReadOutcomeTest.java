package dieterbaier.letterwright.usecases.out;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ReadOutcomeTest {

    private static final byte[] PDF = {37, 80, 68, 70};

    @Test
    void everyOutcomeIsDistinguishable() {
        assertThat(Stream.of(new ReadOutcome.Found(PDF.clone()), new ReadOutcome.Missing())
                .map(outcome -> switch (outcome) {
                    case ReadOutcome.Found found -> "found";
                    case ReadOutcome.Missing missing -> "missing";
                })).containsExactly("found", "missing");
    }

    @Test
    void theFoundPdfCannotBeChangedFromOutside() {
        byte[] pdf = PDF.clone();
        var found = new ReadOutcome.Found(pdf);
        pdf[0] = 9;
        found.pdf()[1] = 9;

        assertThat(found.pdf()).containsExactly(PDF);
    }

    @Test
    void aFoundOutcomeRequiresThePdf() {
        assertThatThrownBy(() -> new ReadOutcome.Found(null)).hasMessageContaining("PDF");
    }
}
