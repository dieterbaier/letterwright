package dieterbaier.letterwright.usecases.out;

import dieterbaier.letterwright.validation.Validate;

/**
 * The outcome of {@link DocumentStore#remove}. A technical error is an exception and leaves the state of the PDF
 * unclear.
 */
public sealed interface RemoveOutcome {

    record Removed() implements RemoveOutcome {}

    /**
     * The store keeps the PDF, for example because of a retention lock in the host's DMS; the reason is for the
     * user.
     */
    record NotRemoved(String reason) implements RemoveOutcome {

        public NotRemoved {
            Validate.notBlank(reason, "The reason for keeping the PDF");
        }
    }

    /** The store confirms that there is no PDF for the reference; there is nothing left to remove. */
    record Missing() implements RemoveOutcome {}
}
