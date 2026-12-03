package dieterbaier.letterwright.adapter.out.host;

import dieterbaier.letterwright.domain.model.BusinessReference;
import dieterbaier.letterwright.domain.model.PdfSize;
import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import dieterbaier.letterwright.domain.model.letter.LetterId;
import dieterbaier.letterwright.domain.model.template.VersionReference;
import dieterbaier.letterwright.spi.DocumentKey;
import dieterbaier.letterwright.spi.DocumentStorage;
import dieterbaier.letterwright.spi.LoadResult;
import dieterbaier.letterwright.spi.RemoveResult;
import dieterbaier.letterwright.spi.StoreRequest;
import dieterbaier.letterwright.usecases.out.DocumentStore;
import dieterbaier.letterwright.usecases.out.ReadOutcome;
import dieterbaier.letterwright.usecases.out.RemoveOutcome;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Stores the PDFs in the host's DMS through its {@link DocumentStorage} (ADR-025, ADR-026). The host lies outside the
 * trust boundary: if it returns {@code null} or reports a stored PDF without having read the stream completely, the
 * adapter reports this as {@link HostContractViolated}. Skipped bytes do not count as read. It passes an exception of the host through unchanged; it is a
 * technical error.
 *
 * <p>Whether a loaded PDF is unchanged, the core decides with size and checksum; the adapter passes the host's stream
 * on as it is.
 */
public final class HostDocumentStore implements DocumentStore {

    private final DocumentStorage storage;

    public HostDocumentStore(DocumentStorage storage) {
        this.storage = storage;
    }

    /**
     * The host gets a stream that counts what it reads and refuses every read after {@code store} has returned, so a
     * host that keeps the stream fails visibly instead of reading bytes that are no longer its business.
     */
    @Override
    public DocumentReference put(InputStream pdf, PdfSize size, LetterId letter, BusinessReference reference,
            VersionReference letterTemplate, Instant created) {
        var lent = new LentStream(pdf);
        @Nullable DocumentKey key;
        try {
            key = storage.store(new StoreRequest(lent, size.bytes(), letter.value(), Mapping.toSpi(reference),
                    Mapping.toSpi(letterTemplate), created));
        } finally {
            lent.giveBack();
        }
        if (key == null) {
            throw new HostContractViolated("The DocumentStorage of the host returned null instead of a key");
        }
        if (lent.read < size.bytes()) {
            throw new HostContractViolated("The DocumentStorage of the host returned a key after reading "
                    + lent.read + " of " + size.bytes() + " bytes of the PDF");
        }
        return new DocumentReference(key.value());
    }

    @Override
    public ReadOutcome read(DocumentReference document) {
        @Nullable LoadResult answer = storage.load(new DocumentKey(document.value()));
        if (answer == null) {
            throw new HostContractViolated("The DocumentStorage of the host returned null instead of a LoadResult");
        }
        return switch (answer) {
            case LoadResult.Found found -> new ReadOutcome.Found(found.content());
            case LoadResult.Missing missing -> new ReadOutcome.Missing();
        };
    }

    @Override
    public RemoveOutcome remove(DocumentReference document) {
        @Nullable RemoveResult answer = storage.remove(new DocumentKey(document.value()));
        if (answer == null) {
            throw new HostContractViolated("The DocumentStorage of the host returned null instead of a"
                    + " RemoveResult");
        }
        return switch (answer) {
            case RemoveResult.Removed removed -> new RemoveOutcome.Removed();
            case RemoveResult.NotRemoved kept -> new RemoveOutcome.NotRemoved(kept.reason());
            case RemoveResult.Missing missing -> new RemoveOutcome.Missing();
        };
    }

    /**
     * The library's stream as the host sees it during {@code store}. It extends {@link InputStream} directly, so that
     * {@code readAllBytes}, {@code transferTo} and the other defaults all go through the counting {@link #read}.
     * Closing it does not close the library's stream; that stays with the caller.
     */
    private static final class LentStream extends InputStream {

        private final InputStream pdf;
        long read;
        private boolean givenBack;

        LentStream(InputStream pdf) {
            this.pdf = pdf;
        }

        @Override
        public int read() throws IOException {
            checkLent();
            int next = pdf.read();
            read += next == -1 ? 0 : 1;
            return next;
        }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            checkLent();
            int count = pdf.read(target, offset, length);
            read += Math.max(count, 0);
            return count;
        }

        /**
         * Skipping is refused: the default of {@link InputStream} would skip by reading and count the skipped bytes as
         * read, so a host could return a key without having received the PDF. {@code skipNBytes} falls back to
         * {@link #read()} when {@code skip} returns 0, so returning 0 would not prevent it; an exception does.
         */
        @Override
        public long skip(long count) throws IOException {
            checkLent();
            if (count > 0) {
                throw new IOException("The stream of the PDF must be read, not skipped");
            }
            return 0;
        }

        @Override
        public int available() throws IOException {
            checkLent();
            return pdf.available();
        }

        @Override
        public void close() {
            // The library closes its stream itself after store has returned (ADR-026).
        }

        void giveBack() {
            givenBack = true;
        }

        private void checkLent() throws IOException {
            if (givenBack) {
                throw new IOException("The stream of the PDF belongs to the library again; read it within store");
            }
        }
    }
}
