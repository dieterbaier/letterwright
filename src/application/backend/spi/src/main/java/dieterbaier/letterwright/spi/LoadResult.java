package dieterbaier.letterwright.spi;

import java.io.InputStream;

/**
 * How the {@link DocumentStorage} answers a load. A result is created with {@link #found(InputStream)} or
 * {@link #missing()}. A technical error is an exception, never {@link #missing()}.
 */
public sealed interface LoadResult {

    /**
     * The DMS has the PDF.
     *
     * @param content the bytes as stored; from now on the stream belongs to the library, which reads and closes it
     */
    static LoadResult found(InputStream content) {
        return new Found(content);
    }

    /** The DMS confirms that there is no PDF for the key, for example because it was deleted there. */
    static LoadResult missing() {
        return new Missing();
    }

    /** See {@link #found(InputStream)}. */
    record Found(InputStream content) implements LoadResult {

        public Found {
            Require.value(content, "The content of the PDF");
        }
    }

    /** See {@link #missing()}. */
    record Missing() implements LoadResult {
    }
}
