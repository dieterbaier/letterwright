package dieterbaier.letterwright.domain.model;

import static dieterbaier.letterwright.domain.model.Checks.rejects;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PdfSizeTest {

    @ParameterizedTest
    @ValueSource(ints = {1, Integer.MAX_VALUE})
    void aPdfHasAtLeastOneByte(int bytes) {
        assertThat(new PdfSize(bytes).bytes()).isEqualTo(bytes);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void rejectsAnEmptyOrNegativeSize(int bytes) {
        rejects(() -> new PdfSize(bytes), "size of the PDF");
    }
}
