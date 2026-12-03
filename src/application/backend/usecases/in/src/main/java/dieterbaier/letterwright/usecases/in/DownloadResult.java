package dieterbaier.letterwright.usecases.in;

import dieterbaier.letterwright.domain.model.Pdf;
import dieterbaier.letterwright.domain.model.letter.Letter;
import dieterbaier.letterwright.validation.Validate;

/** The outcome of downloading a letter. Only {@link Delivered} contains a PDF. */
public sealed interface DownloadResult {

    /** The PDF with the same size and checksum as when it was saved (QS-008, ADR-026). */
    record Delivered(Letter letter, Pdf pdf) implements DownloadResult {

        public Delivered {
            Validate.required(letter, "The letter");
            Validate.required(pdf, "The PDF");
        }
    }

    /**
     * The letter does not exist, is logically deleted, or the user may not download it. The cases are deliberately
     * indistinguishable (QS-009).
     */
    record Unknown() implements DownloadResult {}

    /**
     * The letter exists and the user may download it, but the document store confirms that its PDF is missing, for
     * example because the host's DMS deleted it (ADR-025).
     */
    record PdfMissing() implements DownloadResult {}

    /**
     * The document store delivers more bytes, fewer bytes or bytes with another checksum than when saving. Nothing is
     * delivered, because the library hands out only the PDF that was checked (ADR-007, QS-008, ADR-026).
     */
    record PdfChanged() implements DownloadResult {}
}
