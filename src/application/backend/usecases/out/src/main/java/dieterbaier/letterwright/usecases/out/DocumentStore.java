package dieterbaier.letterwright.usecases.out;

import dieterbaier.letterwright.domain.model.BusinessReference;
import dieterbaier.letterwright.domain.model.PdfSize;
import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import dieterbaier.letterwright.domain.model.letter.LetterId;
import dieterbaier.letterwright.domain.model.template.VersionReference;
import java.io.InputStream;
import java.time.Instant;

/**
 * Stores the PDF of a letter. Only the store knows what a document reference means. The store need not belong to the
 * library: in the host's DMS a PDF can be missing, and removing it can be refused (ADR-025).
 */
public interface DocumentStore {

    /**
     * The letter does not exist yet when its PDF is stored (ADR-021); the details let a host's DMS file the PDF with
     * the letter it will belong to.
     *
     * <p>The stream belongs to the caller, who closes it after the call; the store does not keep it. If the store
     * returns a reference, it has read the stream completely (ADR-026).
     */
    DocumentReference put(InputStream pdf, PdfSize size, LetterId letter, BusinessReference reference, VersionReference letterTemplate,
            Instant created);

    /** Found contains the stream as the store delivers it; the caller reads and closes it (ADR-026). */
    ReadOutcome read(DocumentReference document);

    /** For a PDF that no letter refers to (any more): never saved or hard deleted. */
    RemoveOutcome remove(DocumentReference document);
}
