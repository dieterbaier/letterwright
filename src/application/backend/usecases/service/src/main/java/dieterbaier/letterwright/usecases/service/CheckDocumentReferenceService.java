package dieterbaier.letterwright.usecases.service;

import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import dieterbaier.letterwright.usecases.in.CheckDocumentReference;
import dieterbaier.letterwright.usecases.out.LetterRepository;

/** Asks no permission: the query answers only for the PDF, never with a letter or its content (ADR-025). */
public final class CheckDocumentReferenceService implements CheckDocumentReference {

    private final LetterRepository letters;

    public CheckDocumentReferenceService(LetterRepository letters) {
        this.letters = letters;
    }

    @Override
    public boolean isReferenced(DocumentReference document) {
        return letters.refersTo(document);
    }
}
