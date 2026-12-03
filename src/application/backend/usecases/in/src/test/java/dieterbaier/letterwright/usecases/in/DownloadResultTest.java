package dieterbaier.letterwright.usecases.in;

import static dieterbaier.letterwright.usecases.in.TestLetters.PDF;
import static dieterbaier.letterwright.usecases.in.TestLetters.LETTER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dieterbaier.letterwright.domain.model.Pdf;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class DownloadResultTest {

    /** This is how an inbound adapter tells the results apart; the compiler checks that none is missing. */
    @Test
    void everyResultIsDistinguishable() {
        assertThat(Stream.of(new DownloadResult.Delivered(LETTER, Pdf.of(PDF)), new DownloadResult.Unknown(),
                new DownloadResult.PdfMissing(), new DownloadResult.PdfChanged())
                .map(result -> switch (result) {
                    case DownloadResult.Delivered delivered -> 200;
                    case DownloadResult.Unknown unknown -> 404;
                    case DownloadResult.PdfMissing missing -> 410;
                    case DownloadResult.PdfChanged changed -> 500;
                })).containsExactly(200, 404, 410, 500);
    }

    @Test
    void theDeliveredResultCarriesLetterAndCheckedPdf() {
        var delivered = new DownloadResult.Delivered(LETTER, Pdf.of(PDF));

        assertThat(delivered.letter()).isEqualTo(LETTER);
        assertThat(delivered.pdf()).isEqualTo(Pdf.of(PDF));
    }

    @Test
    void requiredAttributes() {
        assertThatThrownBy(() -> new DownloadResult.Delivered(null, Pdf.of(PDF))).hasMessageContaining("letter");
        assertThatThrownBy(() -> new DownloadResult.Delivered(LETTER, null)).hasMessageContaining("PDF");
    }
}
