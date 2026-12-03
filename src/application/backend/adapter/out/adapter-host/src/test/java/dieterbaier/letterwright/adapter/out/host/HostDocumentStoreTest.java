package dieterbaier.letterwright.adapter.out.host;

import static dieterbaier.letterwright.adapter.out.host.TestData.CREATED;
import static dieterbaier.letterwright.adapter.out.host.TestData.CUSTOMER;
import static dieterbaier.letterwright.adapter.out.host.TestData.CUSTOMER_IN_SPI;
import static dieterbaier.letterwright.adapter.out.host.TestData.LETTER;
import static dieterbaier.letterwright.adapter.out.host.TestData.nullFromHost;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dieterbaier.letterwright.domain.model.Pdf;
import dieterbaier.letterwright.domain.model.PdfSize;
import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import dieterbaier.letterwright.spi.DocumentKey;
import dieterbaier.letterwright.spi.DocumentStorage;
import dieterbaier.letterwright.spi.LetterTemplateVersion;
import dieterbaier.letterwright.spi.LoadResult;
import dieterbaier.letterwright.spi.RemoveResult;
import dieterbaier.letterwright.spi.StoreRequest;
import dieterbaier.letterwright.usecases.out.ReadOutcome;
import dieterbaier.letterwright.usecases.out.RemoveOutcome;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Bridge to {@code features/letters/document-storage.feature}: one test per scenario, named after the scenario title,
 * except the first scenario, which the starter checks. The other tests support them.
 */
class HostDocumentStoreTest {

    private static final byte[] PDF = "%PDF-1.7 payment reminder".getBytes(StandardCharsets.US_ASCII);
    private static final PdfSize SIZE = new PdfSize(PDF.length);
    private static final DocumentReference DOCUMENT = new DocumentReference("dms/4711/1");
    private static final DocumentKey KEY_IN_SPI = new DocumentKey("dms/4711/1");

    private final Storage storage = new Storage();
    private final HostDocumentStore store = new HostDocumentStore(storage);

    @Test
    void theHostFilesThePdfWithTheLetterItWillBelongTo() {
        DocumentReference document = store.put(new ByteArrayInputStream(PDF), SIZE, LETTER.id(), CUSTOMER,
                LETTER.letterTemplate(), CREATED);

        assertThat(document).isEqualTo(DOCUMENT);
        StoreRequest request = storage.requests.getFirst();
        assertThat(request.size()).isEqualTo(PDF.length);
        assertThat(request.letterId()).isEqualTo(LETTER.id().value());
        assertThat(request.reference()).isEqualTo(CUSTOMER_IN_SPI);
        assertThat(request.letterTemplate()).isEqualTo(new LetterTemplateVersion(
                LETTER.letterTemplate().template().value(), LETTER.letterTemplate().number().value()));
        assertThat(request.created()).isEqualTo(CREATED);
        assertThat(storage.stored).isEqualTo(PDF);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"readAllBytes", "transferTo", "read byte by byte"})
    void everyWayOfReadingTheStreamCountsAsComplete(String way) {
        storage.storing = request -> {
            readCompletely(request.content(), way);
            return KEY_IN_SPI;
        };

        assertThat(put()).isEqualTo(DOCUMENT);
    }

    @Test
    void closingTheStreamDoesNotCloseTheStreamOfTheLibrary() {
        var library = new TrackedStream(PDF);
        storage.storing = request -> {
            try (InputStream content = request.content()) {
                content.readAllBytes();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return KEY_IN_SPI;
        };

        store.put(library, SIZE, LETTER.id(), CUSTOMER, LETTER.letterTemplate(), CREATED);

        assertThat(library.closed).as("the caller closes its stream").isFalse();
    }

    @Test
    void aKeyForAPdfTheHostHasNotReadCompletelyIsAContractViolation() {
        storage.storing = request -> {
            try {
                request.content().readNBytes(PDF.length - 1);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return KEY_IN_SPI;
        };

        assertThatThrownBy(this::put).isInstanceOf(HostContractViolated.class)
                .hasMessageContaining((PDF.length - 1) + " of " + PDF.length);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"skip", "skipNBytes"})
    void skippingThePdfInsteadOfReadingItIsRefused(String way) {
        storage.storing = request -> {
            try {
                if (way.equals("skip")) {
                    request.content().skip(request.size());
                } else {
                    request.content().skipNBytes(request.size());
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return KEY_IN_SPI;
        };

        assertThatThrownBy(this::put).isInstanceOf(UncheckedIOException.class)
                .hasRootCauseMessage("The stream of the PDF must be read, not skipped");
    }

    @Test
    void skippingNothingIsHarmless() {
        storage.storing = request -> {
            try {
                assertThat(request.content().skip(0)).isZero();
                assertThat(request.content().skip(-1)).isZero();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            readCompletely(request.content(), "readAllBytes");
            return KEY_IN_SPI;
        };

        assertThat(put()).isEqualTo(DOCUMENT);
    }

    @Test
    void theHostCannotReadThePdfAfterStoringHasEnded() {
        List<InputStream> kept = new ArrayList<>();
        storage.storing = request -> {
            kept.add(request.content());
            readCompletely(request.content(), "readAllBytes");
            return KEY_IN_SPI;
        };
        put();

        InputStream later = kept.getFirst();
        assertThatThrownBy(later::read).isInstanceOf(IOException.class).hasMessageContaining("within store");
        assertThatThrownBy(() -> later.read(new byte[1], 0, 1)).isInstanceOf(IOException.class);
        assertThatThrownBy(later::available).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> later.skip(1)).isInstanceOf(IOException.class).hasMessageContaining("within store");
    }

    @Test
    void theStreamIsGivenBackAlsoWhenTheHostFails() {
        List<InputStream> kept = new ArrayList<>();
        storage.storing = request -> {
            kept.add(request.content());
            throw new IllegalStateException("DMS unreachable");
        };

        assertThatThrownBy(this::put).hasMessage("DMS unreachable");
        assertThatThrownBy(kept.getFirst()::read).isInstanceOf(IOException.class);
    }

    @Test
    void nullInsteadOfAKeyIsAContractViolation() {
        storage.storing = request -> nullFromHost();

        assertThatThrownBy(this::put).isInstanceOf(HostContractViolated.class).hasMessageContaining("null");
    }

    @Test
    void aFoundPdfIsPassedOnAsTheHostDeliversIt() {
        InputStream content = new ByteArrayInputStream(PDF);
        storage.loading = key -> LoadResult.found(content);

        assertThat(store.read(DOCUMENT)).isEqualTo(new ReadOutcome.Found(content));
        assertThat(storage.loaded).containsExactly(KEY_IN_SPI);
    }

    @Test
    void aMissingPdfIsReportedAsMissing() {
        storage.loading = key -> LoadResult.missing();

        assertThat(store.read(DOCUMENT)).isEqualTo(new ReadOutcome.Missing());
    }

    @Test
    void nullInsteadOfALoadResultIsAContractViolation() {
        storage.loading = key -> nullFromHost();

        assertThatThrownBy(() -> store.read(DOCUMENT)).isInstanceOf(HostContractViolated.class)
                .hasMessageContaining("null");
    }

    @Test
    void theRemovalOutcomesOfTheHostAreKept() {
        storage.removing = key -> RemoveResult.removed();
        assertThat(store.remove(DOCUMENT)).isEqualTo(new RemoveOutcome.Removed());

        storage.removing = key -> RemoveResult.notRemoved("Retention lock until 2036");
        assertThat(store.remove(DOCUMENT)).isEqualTo(new RemoveOutcome.NotRemoved("Retention lock until 2036"));

        storage.removing = key -> RemoveResult.missing();
        assertThat(store.remove(DOCUMENT)).isEqualTo(new RemoveOutcome.Missing());

        assertThat(storage.removed).containsOnly(KEY_IN_SPI);
    }

    @Test
    void nullInsteadOfARemoveResultIsAContractViolation() {
        storage.removing = key -> nullFromHost();

        assertThatThrownBy(() -> store.remove(DOCUMENT)).isInstanceOf(HostContractViolated.class)
                .hasMessageContaining("null");
    }

    @Test
    void anExceptionOfTheHostStaysUnchanged() {
        var error = new IllegalStateException("Timeout of the DMS");
        storage.storing = request -> {
            throw error;
        };
        storage.loading = key -> {
            throw error;
        };
        storage.removing = key -> {
            throw error;
        };

        assertThatThrownBy(this::put).isSameAs(error);
        assertThatThrownBy(() -> store.read(DOCUMENT)).isSameAs(error);
        assertThatThrownBy(() -> store.remove(DOCUMENT)).isSameAs(error);
    }

    /** The library's side of the contract (ADR-026): what the core does with the stream the adapter passes on. */
    @Test
    void aStorageThatDeliversMoreBytesYieldsAChangedPdfAndTheStreamIsClosed() {
        var delivered = new TrackedStream(Arrays.copyOf(PDF, PDF.length + 1));
        storage.loading = key -> LoadResult.found(delivered);

        var found = (ReadOutcome.Found) store.read(DOCUMENT);

        assertThat(Pdf.read(found.pdf(), SIZE, Pdf.of(PDF).checksum())).isEmpty();
        assertThat(delivered.closed).isTrue();
    }

    /** The library's side of the contract (ADR-026), see above. */
    @Test
    void aStorageThatDeliversFewerBytesYieldsAChangedPdfAndTheStreamIsClosed() {
        var delivered = new TrackedStream(Arrays.copyOf(PDF, PDF.length - 1));
        storage.loading = key -> LoadResult.found(delivered);

        var found = (ReadOutcome.Found) store.read(DOCUMENT);

        assertThat(Pdf.read(found.pdf(), SIZE, Pdf.of(PDF).checksum())).isEmpty();
        assertThat(delivered.closed).isTrue();
    }

    private DocumentReference put() {
        return store.put(new ByteArrayInputStream(PDF), SIZE, LETTER.id(), CUSTOMER, LETTER.letterTemplate(),
                CREATED);
    }

    private static void readCompletely(InputStream content, String way) {
        try {
            switch (way) {
                case "readAllBytes" -> content.readAllBytes();
                case "transferTo" -> content.transferTo(new ByteArrayOutputStream());
                default -> {
                    while (content.read() != -1) {
                        // read byte by byte
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A DMS whose answers the tests set; by default it stores and loads in memory. */
    private static final class Storage implements DocumentStorage {

        final List<StoreRequest> requests = new ArrayList<>();
        final List<DocumentKey> loaded = new ArrayList<>();
        final List<DocumentKey> removed = new ArrayList<>();
        byte[] stored = new byte[0];
        Function<StoreRequest, DocumentKey> storing = this::storeInMemory;
        Function<DocumentKey, LoadResult> loading = key -> LoadResult.missing();
        Function<DocumentKey, RemoveResult> removing = key -> RemoveResult.removed();

        @Override
        public DocumentKey store(StoreRequest request) {
            requests.add(request);
            return storing.apply(request);
        }

        @Override
        public LoadResult load(DocumentKey key) {
            loaded.add(key);
            return loading.apply(key);
        }

        @Override
        public RemoveResult remove(DocumentKey key) {
            removed.add(key);
            return removing.apply(key);
        }

        private DocumentKey storeInMemory(StoreRequest request) {
            try {
                stored = request.content().readAllBytes();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return KEY_IN_SPI;
        }
    }

    /** Records whether it was closed. */
    private static final class TrackedStream extends ByteArrayInputStream {

        boolean closed;

        TrackedStream(byte[] content) {
            super(content);
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }
    }
}
