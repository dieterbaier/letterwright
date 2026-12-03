package dieterbaier.letterwright.usecases.out;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ReadOutcomeTest {

    private static final byte[] PDF = {37, 80, 68, 70};

    @Test
    void everyOutcomeIsDistinguishable() {
        assertThat(Stream.of(new ReadOutcome.Found(new ByteArrayInputStream(PDF)), new ReadOutcome.Missing())
                .map(outcome -> switch (outcome) {
                    case ReadOutcome.Found found -> "found";
                    case ReadOutcome.Missing missing -> "missing";
                })).containsExactly("found", "missing");
    }

    @Test
    void aFoundOutcomeHandsOverTheStreamAsTheStoreDeliversIt() {
        InputStream stream = new ByteArrayInputStream(PDF);

        assertThat(new ReadOutcome.Found(stream).pdf()).isSameAs(stream);
    }

    @Test
    void aFoundOutcomeRequiresThePdf() {
        assertThatThrownBy(() -> new ReadOutcome.Found(null)).hasMessageContaining("PDF");
    }
}
