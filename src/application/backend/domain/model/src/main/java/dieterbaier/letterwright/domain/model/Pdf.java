package dieterbaier.letterwright.domain.model;

import dieterbaier.letterwright.validation.Validate;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.Optional;
import org.jmolecules.ddd.annotation.ValueObject;

/**
 * The bytes of a PDF with their checksum and size (ADR-026). Immutable: the content goes out only as a stream or by
 * writing it, never as an array, so nobody can change it after the check. The bytes are copied once and the checksum is
 * computed once.
 */
@ValueObject
public final class Pdf {

    private static final int CHUNK = 8192;

    private final byte[] content;
    private final Checksum checksum;
    private final PdfSize size;

    private Pdf(byte[] content, Checksum checksum) {
        this.content = content;
        this.checksum = checksum;
        this.size = new PdfSize(content.length);
    }

    /** A PDF the library has just created, for example after rendering. */
    public static Pdf of(byte[] content) {
        byte[] copy = Validate.required(content, "The content of the PDF").clone();
        return new Pdf(copy, Checksum.of(copy));
    }

    /**
     * Reads a stored PDF and closes the stream, also on errors. It reads at most {@code size} + 1 bytes, so a store that
     * delivers too many bytes is detected at the first additional one. More bytes, fewer bytes or another checksum give
     * an empty result: the PDF has changed since saving (QS-008).
     *
     * @throws UncheckedIOException if reading or closing fails; that is a technical error, not a changed PDF
     */
    public static Optional<Pdf> read(InputStream stored, PdfSize size, Checksum checksum) {
        Validate.required(size, "The size of the PDF");
        Validate.required(checksum, "The checksum of the PDF");
        try (InputStream in = Validate.required(stored, "The stream of the PDF")) {
            byte[] content = new byte[size.bytes()];
            if (in.readNBytes(content, 0, content.length) < content.length || in.read() != -1) {
                return Optional.empty();
            }
            Checksum actual = Checksum.of(content);
            return actual.equals(checksum) ? Optional.of(new Pdf(content, actual)) : Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("Reading the PDF failed", e);
        }
    }

    /** A new stream over the content for every call. */
    public InputStream content() {
        return new ByteArrayInputStream(content);
    }

    /**
     * Writes the content in copied chunks: the target never gets hold of the array, which in Java 21
     * {@code ByteArrayInputStream.transferTo} would hand out.
     */
    public void writeTo(OutputStream target) throws IOException {
        for (int start = 0; start < content.length; start += CHUNK) {
            target.write(Arrays.copyOfRange(content, start, Math.min(start + CHUNK, content.length)));
        }
    }

    public Checksum checksum() {
        return checksum;
    }

    public PdfSize size() {
        return size;
    }

    /** Two PDFs with the same bytes are equal. */
    @Override
    public boolean equals(Object other) {
        return other instanceof Pdf pdf && checksum.equals(pdf.checksum) && Arrays.equals(content, pdf.content);
    }

    @Override
    public int hashCode() {
        return checksum.hashCode();
    }

    @Override
    public String toString() {
        return "Pdf[size=" + size.bytes() + ", checksum=" + checksum.hex() + "]";
    }
}
