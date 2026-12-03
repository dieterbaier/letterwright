package dieterbaier.letterwright.hostcontract;

import dieterbaier.letterwright.spi.DocumentKey;
import dieterbaier.letterwright.spi.DocumentStorage;
import dieterbaier.letterwright.spi.LoadResult;
import dieterbaier.letterwright.spi.RemoveResult;
import dieterbaier.letterwright.spi.StoreRequest;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * A host's DMS in memory, written only against the SPI (ADR-025, ADR-026). It files a PDF under the letter's ID, keeps
 * PDFs under a retention lock, and fails like an unreachable DMS while it is offline. That this class compiles with the
 * host's classpath is part of the proof.
 */
final class ExampleDocumentStorage implements DocumentStorage {

    private final Map<DocumentKey, byte[]> documents = new HashMap<>();
    private final Set<DocumentKey> retained = new HashSet<>();
    private boolean offline;
    private int version;

    /** Reads the stream completely within the call and does not keep it, as the contract requires. */
    @Override
    public DocumentKey store(StoreRequest request) {
        failIfOffline();
        try {
            byte[] pdf = request.content().readAllBytes();
            var key = new DocumentKey("dms/" + request.letterId() + "/" + ++version);
            documents.put(key, pdf);
            return key;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public LoadResult load(DocumentKey key) {
        failIfOffline();
        byte[] pdf = documents.get(key);
        return pdf == null ? LoadResult.missing() : LoadResult.found(new ByteArrayInputStream(pdf));
    }

    @Override
    public RemoveResult remove(DocumentKey key) {
        failIfOffline();
        if (retained.contains(key)) {
            return RemoveResult.notRemoved("The letter is under a retention lock until 2036");
        }
        return documents.remove(key) == null ? RemoveResult.missing() : RemoveResult.removed();
    }

    void retain(DocumentKey key) {
        retained.add(key);
    }

    void goOffline() {
        offline = true;
    }

    /** A technical error is an unchecked exception, never “missing”. */
    private void failIfOffline() {
        if (offline) {
            throw new IllegalStateException("The DMS is unreachable");
        }
    }
}
