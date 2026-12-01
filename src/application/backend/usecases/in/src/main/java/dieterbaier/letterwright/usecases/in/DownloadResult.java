package dieterbaier.letterwright.usecases.in;

import dieterbaier.letterwright.domain.model.letter.Letter;
import dieterbaier.letterwright.validation.Validate;

/** The outcome of downloading a letter. Only {@link Delivered} contains a PDF. */
public sealed interface DownloadResult {

    /**
     * The PDF with the same checksum as when it was saved. A class instead of a record, because a record compares and
     * hands out an array by reference.
     */
    final class Delivered implements DownloadResult {

        private final Letter letter;
        private final byte[] pdf;

        public Delivered(Letter letter, byte[] pdf) {
            this.letter = Validate.required(letter, "The letter");
            this.pdf = Validate.required(pdf, "The PDF").clone();
        }

        public Letter letter() {
            return letter;
        }

        public byte[] pdf() {
            return pdf.clone();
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
     * The document store delivers bytes with a checksum other than when saving. They are not delivered, because the
     * library hands out only the PDF that was checked (ADR-007, QS-008).
     */
    record PdfChanged() implements DownloadResult {}
}
