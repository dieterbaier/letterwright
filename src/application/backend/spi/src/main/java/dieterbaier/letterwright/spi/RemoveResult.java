package dieterbaier.letterwright.spi;

/**
 * How the {@link DocumentStorage} answers a removal. A result is created with {@link #removed()},
 * {@link #notRemoved(String)} or {@link #missing()}. A technical error is an exception and leaves the state of the PDF
 * unclear.
 */
public sealed interface RemoveResult {

    /** The DMS has removed the PDF. */
    static RemoveResult removed() {
        return new Removed();
    }

    /**
     * The DMS keeps the PDF, for example because of a retention lock. The library keeps the letter as well.
     *
     * @param reason why not; the library shows it to the user. Not empty and not only whitespace
     */
    static RemoveResult notRemoved(String reason) {
        return new NotRemoved(reason);
    }

    /** The DMS confirms that there is no PDF for the key; there is nothing left to remove. */
    static RemoveResult missing() {
        return new Missing();
    }

    /** See {@link #removed()}. */
    record Removed() implements RemoveResult {
    }

    /** See {@link #notRemoved(String)}. */
    record NotRemoved(String reason) implements RemoveResult {

        public NotRemoved {
            Require.text(reason, "The reason for keeping the PDF");
        }
    }

    /** See {@link #missing()}. */
    record Missing() implements RemoveResult {
    }
}
