package dieterbaier.letterwright.domain.model;

import dieterbaier.letterwright.validation.Validate;
import org.jmolecules.ddd.annotation.ValueObject;

/**
 * Size of a PDF in bytes, stored with the letter next to its checksum. When reading, it bounds what the library buffers
 * (ADR-026). An {@code int}, because the library holds the whole PDF in memory.
 */
@ValueObject
public record PdfSize(int bytes) {

    public PdfSize {
        Validate.atLeast(bytes, 1, "The size of the PDF");
    }
}
