package dieterbaier.letterwright.spi;

import java.io.InputStream;
import java.time.Instant;
import java.util.UUID;

/**
 * A PDF for the {@link DocumentStorage} to store, with the details the host needs to file it in its DMS.
 *
 * @param content the bytes of the PDF; the host reads them completely within {@link DocumentStorage#store}, without
 *     skipping, and need not close the stream
 * @param size the number of bytes in {@code content}, at least 1
 * @param letterId the ID of the letter the PDF will belong to; the letter does not exist yet
 * @param reference the business reference the letter is created for
 * @param letterTemplate the version of the letter template the letter is created from
 * @param created the time of creation of the letter
 */
public record StoreRequest(
        InputStream content, long size, UUID letterId, BusinessReference reference,
        LetterTemplateVersion letterTemplate, Instant created) {

    public StoreRequest {
        Require.value(content, "The content of the PDF");
        Require.positive(size, "The size of the PDF");
        Require.value(letterId, "The ID of the letter");
        Require.value(reference, "The business reference");
        Require.value(letterTemplate, "The letter template");
        Require.value(created, "The time of creation");
    }
}
