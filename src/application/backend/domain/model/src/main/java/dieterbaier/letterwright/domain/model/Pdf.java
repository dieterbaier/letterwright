package dieterbaier.letterwright.domain.model;

import dieterbaier.letterwright.validation.Validate;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import org.jmolecules.ddd.annotation.ValueObject;

/**
 * The bytes of a PDF with their checksum and size (ADR-026). Immutable: the content goes out only as a stream or by
 * writing it, never as an array, so nobody can change it after the check. Neither the store it is read from nor a
 * target it is written to ever gets hold of the internal array. The bytes are copied once into it and the checksum is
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
     * <p>The store reads into a separate small buffer, never into the internal array: a stream that kept the array it was
     * given could otherwise change the content after the check. The checksum is computed while reading.
     *
     * @throws UncheckedIOException if reading or closing fails; that is a technical error, not a changed PDF
     */
    public static Optional<Pdf> read(InputStream stored, PdfSize size, Checksum checksum) {
        Validate.required(size, "The size of the PDF");
        Validate.required(checksum, "The checksum of the PDF");
        try (InputStream in = Validate.required(stored, "The stream of the PDF")) {
            byte[] content = new byte[size.bytes()];
            byte[] chunk = new byte[(int) Math.min(CHUNK, size.bytes() + 1L)];
            MessageDigest sha256 = Checksum.sha256();
            int total = 0;
            for (int count; (count = in.read(chunk, 0, (int) Math.min(chunk.length, size.bytes() + 1L - total))) != -1;) {
                if (count > content.length - total) {
                    return Optional.empty();
                }
                System.arraycopy(chunk, 0, content, total, count);
                sha256.update(content, total, count);
                total += count;
            }
            if (total < content.length) {
                return Optional.empty();
            }
            Checksum actual = Checksum.completed(sha256);
            return actual.equals(checksum) ? Optional.of(new Pdf(content, actual)) : Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException("Reading the PDF failed", e);
        }
    }

    /**
     * A new stream over the content for every call. Unlike a {@code ByteArrayInputStream}, whose {@code transferTo}
     * hands its array to the target in Java 21, it only ever copies the content into arrays of the caller or of
     * {@link InputStream#transferTo}.
     */
    public InputStream content() {
        return new ContentStream(content);
    }

    public void writeTo(OutputStream target) throws IOException {
        content().transferTo(target);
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

    /** Reads from the array without handing it out; {@code transferTo} is the copying default of {@link InputStream}. */
    private static final class ContentStream extends InputStream {

        private final byte[] content;
        private int position;

        ContentStream(byte[] content) {
            this.content = content;
        }

        @Override
        public int read() {
            return position < content.length ? content[position++] & 0xff : -1;
        }

        @Override
        public int read(byte[] target, int offset, int length) {
            Objects.checkFromIndexSize(offset, length, target.length);
            if (length == 0) {
                return 0;
            }
            if (position >= content.length) {
                return -1;
            }
            int count = Math.min(length, content.length - position);
            System.arraycopy(content, position, target, offset, count);
            position += count;
            return count;
        }

        @Override
        public long skip(long count) {
            int skipped = (int) Math.max(0, Math.min(count, content.length - position));
            position += skipped;
            return skipped;
        }

        @Override
        public int available() {
            return content.length - position;
        }
    }
}
