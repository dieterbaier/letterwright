package dieterbaier.letterwright.usecases.out;

import dieterbaier.letterwright.validation.Validate;
import java.io.InputStream;

/** The outcome of {@link DocumentStore#read}. A technical error is an exception, never {@link Missing}. */
public sealed interface ReadOutcome {

    /**
     * The PDF as the store delivers it. The core reads the stream and closes it, also on errors; whether the bytes are
     * unchanged, size and checksum decide (ADR-026).
     */
    record Found(InputStream pdf) implements ReadOutcome {

        public Found {
            Validate.required(pdf, "The PDF");
        }
    }

    /** The store confirms that there is no PDF for the reference, for example because the host's DMS deleted it. */
    record Missing() implements ReadOutcome {}
}
