package dieterbaier.letterwright.spi;

/**
 * The key under which the host's {@link DocumentStorage} keeps a PDF. Opaque to the library.
 *
 * @param value not empty and not only whitespace
 */
public record DocumentKey(String value) {

    public DocumentKey {
        Require.text(value, "The document key");
    }
}
