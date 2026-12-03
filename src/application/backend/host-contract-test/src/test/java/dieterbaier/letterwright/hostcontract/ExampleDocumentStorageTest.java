package dieterbaier.letterwright.hostcontract;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import dieterbaier.letterwright.spi.BusinessReference;
import dieterbaier.letterwright.spi.DocumentKey;
import dieterbaier.letterwright.spi.LetterTemplateVersion;
import dieterbaier.letterwright.spi.LoadResult;
import dieterbaier.letterwright.spi.RemoveResult;
import dieterbaier.letterwright.spi.StoreRequest;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Proves a storage implementation against the contract of {@code DocumentStorage} (ADR-025, ADR-026): store, load,
 * missing on load, removed, not removed, missing on removal, technical error. What the library does with the streams
 * (reading at most size + 1 bytes, closing, “PDF changed”) is tested in {@code adapter-host} and in the core.
 */
class ExampleDocumentStorageTest {

    private static final byte[] PDF = "%PDF-1.7 payment reminder".getBytes(StandardCharsets.US_ASCII);

    private final ExampleDocumentStorage storage = new ExampleDocumentStorage();
    private final ByteArrayInputStream content = new ByteArrayInputStream(PDF);
    private final StoreRequest request = new StoreRequest(content, PDF.length, UUID.randomUUID(),
            new BusinessReference("Customer", "4711"), new LetterTemplateVersion(UUID.randomUUID(), 1),
            Instant.parse("2026-12-03T10:00:00Z"));

    @Test
    void storeReadsTheStreamCompletelyAndReturnsAKey() {
        DocumentKey key = storage.store(request);

        assertThat(key.value()).isNotBlank();
        assertThat(content.available()).as("read completely before returning").isZero();
    }

    @Test
    void loadDeliversTheStoredBytes() throws IOException {
        DocumentKey key = storage.store(request);

        var found = (LoadResult.Found) storage.load(key);

        try (var stream = found.content()) {
            assertThat(stream.readAllBytes()).isEqualTo(PDF);
        }
    }

    @Test
    void anUnknownKeyIsMissingOnLoad() {
        assertThat(storage.load(new DocumentKey("dms/unknown"))).isEqualTo(LoadResult.missing());
    }

    @Test
    void removeRemovesThePdf() {
        DocumentKey key = storage.store(request);

        assertThat(storage.remove(key)).isEqualTo(RemoveResult.removed());
        assertThat(storage.load(key)).isEqualTo(LoadResult.missing());
    }

    @Test
    void aRetainedPdfIsNotRemovedAndTheReasonIsForTheUser() {
        DocumentKey key = storage.store(request);
        storage.retain(key);

        assertThat(storage.remove(key))
                .isEqualTo(RemoveResult.notRemoved("The letter is under a retention lock until 2036"));
        assertThat(storage.load(key)).isInstanceOf(LoadResult.Found.class);
    }

    @Test
    void anUnknownKeyIsMissingOnRemoval() {
        assertThat(storage.remove(new DocumentKey("dms/unknown"))).isEqualTo(RemoveResult.missing());
    }

    @Test
    void aTechnicalErrorIsAnUncheckedExceptionAndNeverMissing() {
        DocumentKey key = storage.store(request);
        storage.goOffline();

        assertThatIllegalStateException().isThrownBy(() -> storage.store(request));
        assertThatIllegalStateException().isThrownBy(() -> storage.load(key));
        assertThatIllegalStateException().isThrownBy(() -> storage.remove(key));
    }
}
