package dieterbaier.letterwright.spi;

import static dieterbaier.letterwright.spi.Checks.rejects;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

class LoadResultTest {

    @Test
    void aFoundPdfHandsOverTheStreamOfTheHost() {
        InputStream content = new ByteArrayInputStream(new byte[] {37, 80, 68, 70});

        assertThat(LoadResult.found(content)).isEqualTo(new LoadResult.Found(content));
        assertThat(((LoadResult.Found) LoadResult.found(content)).content()).isSameAs(content);
    }

    @Test
    void aFoundPdfNeedsItsContent() {
        rejects(() -> LoadResult.found(null), "The content of the PDF");
    }

    @Test
    void missingIsAValue() {
        assertThat(LoadResult.missing()).isEqualTo(new LoadResult.Missing());
    }
}
