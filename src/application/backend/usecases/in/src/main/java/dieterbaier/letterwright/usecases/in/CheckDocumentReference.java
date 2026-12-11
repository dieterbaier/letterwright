package dieterbaier.letterwright.usecases.in;

import dieterbaier.letterwright.domain.model.letter.DocumentReference;

/**
 * Use case "check document reference": a host with its own DMS asks, per key of its storage, whether a saved letter
 * still refers to the PDF, so that it can clean up orphaned PDFs (ADR-025). A system query: it does not depend on the
 * authorization or visibility of a user, and it counts logically deleted letters as referring. An error is an
 * exception and never an answer, so that it cannot release a PDF for deletion.
 */
public interface CheckDocumentReference {

    boolean isReferenced(DocumentReference document);
}
