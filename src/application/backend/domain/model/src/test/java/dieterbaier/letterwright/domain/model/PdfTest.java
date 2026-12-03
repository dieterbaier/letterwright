package dieterbaier.letterwright.domain.model;

import static dieterbaier.letterwright.domain.model.Checks.rejects;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PdfTest {

    private static final byte[] CONTENT = "%PDF-1.7 letter".getBytes(StandardCharsets.US_ASCII);
    private static final PdfSize SIZE = new PdfSize(CONTENT.length);
    private static final Checksum CHECKSUM = new Checksum(sha256Hex(CONTENT));

    @Test
    void knowsChecksumAndSizeOfItsContent() {
        Pdf pdf = Pdf.of(CONTENT);

        assertThat(pdf.checksum()).isEqualTo(CHECKSUM);
        assertThat(pdf.size()).isEqualTo(SIZE);
    }

    @Test
    void keepsItsContentWhenTheSourceArrayChanges() throws IOException {
        byte[] source = CONTENT.clone();
        Pdf pdf = Pdf.of(source);

        source[0] = 'X';

        assertThat(pdf.content().readAllBytes()).isEqualTo(CONTENT);
    }

    @Test
    void handsOutItsContentAsANewStreamEachTime() throws IOException {
        Pdf pdf = Pdf.of(CONTENT);

        assertThat(pdf.content().readAllBytes()).isEqualTo(CONTENT);
        assertThat(pdf.content().readAllBytes()).isEqualTo(CONTENT);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"writeTo", "content().transferTo"})
    void aTargetNeverGetsHoldOfTheInternalArray(String path) throws IOException {
        byte[] large = new byte[20_000];
        Arrays.fill(large, (byte) 7);
        Pdf pdf = Pdf.of(large);
        var spoiling = new SpoilingOutputStream();

        if (path.equals("writeTo")) {
            pdf.writeTo(spoiling);
        } else {
            pdf.content().transferTo(spoiling);
        }

        assertThat(spoiling.written.toByteArray()).isEqualTo(large);
        assertThat(pdf.content().readAllBytes()).as("unchanged after the target spoiled every array").isEqualTo(large);
    }

    @Test
    void theContentStreamBehavesLikeAnInputStream() throws IOException {
        InputStream content = Pdf.of(CONTENT).content();

        assertThat(content.available()).isEqualTo(CONTENT.length);
        assertThat(content.read()).isEqualTo(CONTENT[0]);
        assertThat(content.read(new byte[1], 0, 0)).isZero();
        assertThat(content.skip(-1)).isZero();
        assertThat(content.skip(2)).isEqualTo(2);
        assertThat(content.readAllBytes()).isEqualTo(Arrays.copyOfRange(CONTENT, 3, CONTENT.length));
        assertThat(content.skip(1)).isZero();
        assertThat(content.read()).isEqualTo(-1);
        assertThat(content.read(new byte[1], 0, 1)).isEqualTo(-1);
        assertThatThrownBy(() -> content.read(new byte[1], 0, 2)).isInstanceOf(IndexOutOfBoundsException.class);
        assertThat(Pdf.of(new byte[] {(byte) 0xff}).content().read()).as("unsigned").isEqualTo(255);
    }

    @Test
    void theStoreNeverGetsHoldOfTheInternalArray() throws IOException {
        var stored = new RetainingStream(CONTENT);

        Pdf pdf = Pdf.read(stored, SIZE, CHECKSUM).orElseThrow();
        stored.spoilEveryBuffer();

        assertThat(pdf.content().readAllBytes()).as("unchanged after the store spoiled its buffers").isEqualTo(CONTENT);
        assertThat(pdf).isEqualTo(Pdf.of(CONTENT));
    }

    @Test
    void readsAnUnchangedPdfAndClosesTheStream() {
        var stored = new TrackedStream(CONTENT);

        assertThat(Pdf.read(stored, SIZE, CHECKSUM)).contains(Pdf.of(CONTENT));
        assertThat(stored.closed).isTrue();
    }

    @Test
    void stopsAtTheFirstAdditionalByte() {
        byte[] longer = Arrays.copyOf(CONTENT, CONTENT.length + 1000);
        var stored = new TrackedStream(longer);

        assertThat(Pdf.read(stored, SIZE, CHECKSUM)).isEmpty();
        assertThat(stored.consumed).as("at most size + 1 bytes read").isEqualTo(CONTENT.length + 1);
        assertThat(stored.closed).isTrue();
    }

    @Test
    void fewerBytesAreAChangedPdf() {
        var stored = new TrackedStream(Arrays.copyOf(CONTENT, CONTENT.length - 1));

        assertThat(Pdf.read(stored, SIZE, CHECKSUM)).isEmpty();
        assertThat(stored.closed).isTrue();
    }

    @Test
    void anotherChecksumWithTheSameSizeIsAChangedPdf() {
        byte[] other = CONTENT.clone();
        other[other.length - 1] = 'X';
        var stored = new TrackedStream(other);

        assertThat(Pdf.read(stored, SIZE, CHECKSUM)).isEmpty();
        assertThat(stored.closed).isTrue();
    }

    @Test
    void aReadErrorIsATechnicalErrorAndTheStreamIsClosed() {
        var stored = new TrackedStream(CONTENT);
        stored.failAfter = 3;

        assertThatThrownBy(() -> Pdf.read(stored, SIZE, CHECKSUM)).isInstanceOf(UncheckedIOException.class)
                .hasRootCauseMessage("Connection to the DMS reset");
        assertThat(stored.closed).isTrue();
    }

    @Test
    void equalityByContent() {
        Pdf pdf = Pdf.of(CONTENT);

        assertThat(Pdf.of(CONTENT)).isEqualTo(pdf).hasSameHashCodeAs(pdf);
        assertThat(Pdf.of("%PDF-1.7 other".getBytes(StandardCharsets.US_ASCII))).isNotEqualTo(pdf);
        assertThat(pdf).isNotEqualTo(CONTENT);
        assertThat(pdf.toString()).contains(CHECKSUM.hex()).contains(String.valueOf(CONTENT.length))
                .doesNotContain("%PDF");
    }

    @Test
    void requiredAttributes() {
        rejects(() -> Pdf.of(null), "content of the PDF");
        rejects(() -> Pdf.of(new byte[0]), "size of the PDF");
        rejects(() -> Pdf.read(null, SIZE, CHECKSUM), "stream of the PDF");
        rejects(() -> Pdf.read(new TrackedStream(CONTENT), null, CHECKSUM), "size of the PDF");
        rejects(() -> Pdf.read(new TrackedStream(CONTENT), SIZE, null), "checksum of the PDF");
    }

    /** Computed here, not with {@link Checksum#of}, so that the test does not repeat the production code. */
    private static String sha256Hex(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Counts the bytes read, can fail after a number of bytes, and records whether it was closed. */
    private static final class TrackedStream extends FilterInputStream {

        int consumed;
        int failAfter = Integer.MAX_VALUE;
        boolean closed;

        TrackedStream(byte[] content) {
            super(new ByteArrayInputStream(content));
        }

        @Override
        public int read() throws IOException {
            failIfDue(1);
            int next = super.read();
            consumed += next == -1 ? 0 : 1;
            return next;
        }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            failIfDue(length);
            int count = super.read(target, offset, Math.min(length, 4));
            consumed += Math.max(count, 0);
            return count;
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }

        private void failIfDue(int length) throws IOException {
            if (consumed + Math.min(length, 4) > failAfter) {
                throw new IOException("Connection to the DMS reset");
            }
        }
    }

    /** Keeps every array it reads into, like a DMS client that could still write into them later. */
    private static final class RetainingStream extends FilterInputStream {

        private final List<byte[]> buffers = new ArrayList<>();

        RetainingStream(byte[] content) {
            super(new ByteArrayInputStream(content));
        }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            buffers.add(target);
            return super.read(target, offset, length);
        }

        void spoilEveryBuffer() {
            buffers.forEach(buffer -> Arrays.fill(buffer, (byte) 0));
        }
    }

    /** Keeps every array it gets and overwrites it afterwards, as a careless or hostile target could. */
    private static final class SpoilingOutputStream extends OutputStream {

        final ByteArrayOutputStream written = new ByteArrayOutputStream();

        @Override
        public void write(int b) {
            written.write(b);
        }

        @Override
        public void write(byte[] source, int offset, int length) {
            written.write(source, offset, length);
            Arrays.fill(source, (byte) 0);
        }
    }
}
