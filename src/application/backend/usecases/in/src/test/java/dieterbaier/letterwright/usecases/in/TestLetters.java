package dieterbaier.letterwright.usecases.in;

import dieterbaier.letterwright.domain.model.BusinessReference;
import dieterbaier.letterwright.domain.model.Checksum;
import dieterbaier.letterwright.domain.model.PdfSize;
import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import dieterbaier.letterwright.domain.model.letter.Letter;
import dieterbaier.letterwright.domain.model.letter.LetterId;
import dieterbaier.letterwright.domain.model.letter.LetterState;
import dieterbaier.letterwright.domain.model.snapshot.SnapshotId;
import dieterbaier.letterwright.domain.model.template.VersionNumber;
import dieterbaier.letterwright.domain.model.template.VersionReference;
import dieterbaier.letterwright.domain.model.template.TemplateId;
import java.time.Instant;

/** A saved letter for the tests of the result types. */
final class TestLetters {

    /** Read only; to change it, take a copy. */
    static final byte[] PDF = {1, 2, 3};
    static final Letter LETTER = Letter.restore(LetterId.generate(), SnapshotId.generate(),
            new BusinessReference("Customer", "4711"), new VersionReference(TemplateId.generate(), VersionNumber.FIRST),
            new VersionReference(TemplateId.generate(), VersionNumber.FIRST), new DocumentReference("store/1"),
            Checksum.of(PDF), new PdfSize(PDF.length), Instant.parse("2026-11-22T10:00:00Z"), new LetterState.Visible());

    private TestLetters() {
    }
}
