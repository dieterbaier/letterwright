package dieterbaier.letterwright.usecases.out;

import dieterbaier.letterwright.domain.model.BusinessReference;
import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import dieterbaier.letterwright.domain.model.letter.LetterId;
import dieterbaier.letterwright.domain.model.template.VersionReference;
import java.time.Instant;

/**
 * Stores the PDF of a letter. Only the store knows what a document reference means. The store need not belong to the
 * library: in the host's DMS a PDF can be missing, and removing it can be refused (ADR-025).
 */
public interface DocumentStore {

    /**
     * The letter does not exist yet when its PDF is stored (ADR-021); the details let a host's DMS file the PDF with
     * the letter it will belong to.
     */
    DocumentReference put(byte[] pdf, LetterId letter, BusinessReference reference, VersionReference letterTemplate,
            Instant created);

    /** Found contains the bytes as the store delivers them; whether they are unchanged, the checksum decides. */
    ReadOutcome read(DocumentReference document);

    /** For a PDF that no letter refers to (any more): never saved or hard deleted. */
    RemoveOutcome remove(DocumentReference document);
}
