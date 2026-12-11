package dieterbaier.letterwright.usecases.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dieterbaier.letterwright.domain.model.BusinessReference;
import dieterbaier.letterwright.domain.model.Checksum;
import dieterbaier.letterwright.domain.model.PdfSize;
import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import dieterbaier.letterwright.domain.model.letter.Letter;
import dieterbaier.letterwright.domain.model.letter.LetterId;
import dieterbaier.letterwright.domain.model.letter.LetterState;
import dieterbaier.letterwright.domain.model.snapshot.SnapshotId;
import dieterbaier.letterwright.domain.model.template.TemplateId;
import dieterbaier.letterwright.domain.model.template.VersionNumber;
import dieterbaier.letterwright.domain.model.template.VersionReference;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Bridge to {@code features/letters/check-document-reference.feature}: one test per scenario, named after the scenario
 * title. The outbound ports are {@link Fakes}.
 */
class CheckDocumentReferenceServiceTest {

    private static final Instant SAVED = Instant.parse("2026-12-11T09:00:00Z");
    private static final DocumentReference KEY_1 = new DocumentReference("dms/4711-1");
    private static final DocumentReference KEY_2 = new DocumentReference("dms/4711-2");

    private final Fakes.Host host = new Fakes.Host();
    private final Fakes.LetterStore letters = new Fakes.LetterStore(new Fakes.Snapshots());
    private final CheckDocumentReferenceService check = new CheckDocumentReferenceService(letters);

    // Background: a letter for customer 4711 with its PDF under key "dms/4711-1".
    private final Letter reminder = letters.store(Letter.restore(LetterId.generate(), SnapshotId.generate(),
            new BusinessReference("Customer", "4711"),
            new VersionReference(TemplateId.generate(), VersionNumber.FIRST),
            new VersionReference(TemplateId.generate(), VersionNumber.FIRST), KEY_1, Checksum.of(new byte[] {1}),
            new PdfSize(1), SAVED, new LetterState.Visible()));

    @Test
    void aKeyALetterRefersToIsReferenced() {
        assertThat(check.isReferenced(KEY_1)).isTrue();
    }

    @Test
    void aKeyNoLetterRefersToIsNotReferenced() {
        assertThat(check.isReferenced(KEY_2)).isFalse();
    }

    @Test
    void aLogicallyDeletedLetterStillRefersToItsPdf() {
        letters.replace(reminder.logicallyDeleted(SAVED.plusSeconds(60)));

        assertThat(check.isReferenced(KEY_1)).isTrue();
    }

    /** The service has no access to {@code Permissions} at all; the host fake grants nothing. */
    @Test
    void theAnswerDoesNotDependOnAnyAuthorization() {
        assertThat(check.isReferenced(KEY_1)).isTrue();
        assertThat(host.wasAsked()).isFalse();
    }

    @Test
    void anErrorOfTheRepositoryIsNeverAnAnswer() {
        IllegalStateException failure = new IllegalStateException("database unavailable");
        letters.referenceFailure = Optional.of(failure);

        assertThatThrownBy(() -> check.isReferenced(KEY_1)).isSameAs(failure);
    }
}
