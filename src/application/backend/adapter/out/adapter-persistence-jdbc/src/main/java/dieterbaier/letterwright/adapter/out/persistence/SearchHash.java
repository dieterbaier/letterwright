package dieterbaier.letterwright.adapter.out.persistence;

import dieterbaier.letterwright.domain.model.Checksum;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * The indexed SHA-256 hash of a value from the host that is stored as text without a length limit (ADR-006). Not every
 * database can index such a column, so queries find the rows by this hash and then compare the full value as well.
 *
 * <p>Several parts are encoded with their length in front, so that {@code ("ab", "c")} and {@code ("a", "bc")} get
 * different hashes.
 */
final class SearchHash {

    private SearchHash() {
    }

    static String of(String... parts) {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        for (String part : parts) {
            byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
            encoded.writeBytes((bytes.length + ":").getBytes(StandardCharsets.US_ASCII));
            encoded.writeBytes(bytes);
        }
        return Checksum.of(encoded.toByteArray()).hex();
    }
}
