package dieterbaier.letterwright.spi;

import static dieterbaier.letterwright.spi.Checks.rejects;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class StoreRequestTest {

    private final InputStream content = new ByteArrayInputStream(new byte[] {37, 80, 68, 70});
    private final UUID letter = UUID.randomUUID();
    private final BusinessReference customer = new BusinessReference("Customer", "4711");
    private final LetterTemplateVersion reminder = new LetterTemplateVersion(UUID.randomUUID(), 2);
    private final Instant created = Instant.parse("2026-12-03T10:00:00Z");

    @Test
    void carriesThePdfAndWhereItBelongs() {
        var request = new StoreRequest(content, 4, letter, customer, reminder, created);

        assertThat(request.content()).isSameAs(content);
        assertThat(request.size()).isEqualTo(4);
        assertThat(request.letterId()).isEqualTo(letter);
        assertThat(request.reference()).isEqualTo(customer);
        assertThat(request.letterTemplate()).isEqualTo(reminder);
        assertThat(request.created()).isEqualTo(created);
    }

    @Test
    void rejectsMissingValues() {
        rejects(() -> new StoreRequest(null, 4, letter, customer, reminder, created), "The content of the PDF");
        rejects(() -> new StoreRequest(content, 4, null, customer, reminder, created), "The ID of the letter");
        rejects(() -> new StoreRequest(content, 4, letter, null, reminder, created), "The business reference");
        rejects(() -> new StoreRequest(content, 4, letter, customer, null, created), "The letter template");
        rejects(() -> new StoreRequest(content, 4, letter, customer, reminder, null), "The time of creation");
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void aPdfHasAtLeastOneByte(long size) {
        rejects(() -> new StoreRequest(content, size, letter, customer, reminder, created), "The size of the PDF");
    }
}
