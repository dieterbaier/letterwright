package dieterbaier.letterwright.usecases.out;

import dieterbaier.letterwright.validation.Validate;

/** The outcome of {@link DocumentStore#read}. A technical error is an exception, never {@link Missing}. */
public sealed interface ReadOutcome {

    /** A class instead of a record, because a record compares and hands out an array by reference. */
    final class Found implements ReadOutcome {

        private final byte[] pdf;

        public Found(byte[] pdf) {
            this.pdf = Validate.required(pdf, "The PDF").clone();
        }

        public byte[] pdf() {
            return pdf.clone();
        }
    }

    /** The store confirms that there is no PDF for the reference, for example because the host's DMS deleted it. */
    record Missing() implements ReadOutcome {}
}
