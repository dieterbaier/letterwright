package dieterbaier.letterwright.usecases.service;

import dieterbaier.letterwright.domain.model.UserId;
import dieterbaier.letterwright.domain.model.LetterAction;
import dieterbaier.letterwright.domain.model.Pdf;
import dieterbaier.letterwright.domain.model.letter.Letter;
import dieterbaier.letterwright.domain.model.letter.LetterId;
import dieterbaier.letterwright.usecases.in.DownloadResult;
import dieterbaier.letterwright.usecases.in.DownloadLetter;
import dieterbaier.letterwright.usecases.out.Permissions;
import dieterbaier.letterwright.usecases.out.DocumentStore;
import dieterbaier.letterwright.usecases.out.LetterRepository;
import dieterbaier.letterwright.usecases.out.ReadOutcome;

/**
 * A non-existent, a logically deleted and a forbidden letter all yield the same {@code Unknown} (QS-009). Only then
 * does it read the PDF, so a missing or changed PDF tells nothing to a user who may not download the letter. It
 * delivers the PDF only with the size and checksum from saving, and only after reading it completely (QS-008,
 * ADR-026).
 */
public final class DownloadLetterService implements DownloadLetter {

    private final LetterRepository letters;
    private final Permissions permissions;
    private final DocumentStore documents;

    public DownloadLetterService(LetterRepository letters, Permissions permissions, DocumentStore documents) {
        this.letters = letters;
        this.permissions = permissions;
        this.documents = documents;
    }

    @Override
    public DownloadResult load(UserId user, LetterId id) {
        return letters.load(id)
                .filter(Letter::isVisible)
                .filter(found -> permissions.may(user, LetterAction.DOWNLOAD, found.reference()))
                .map(this::deliver)
                .orElseGet(DownloadResult.Unknown::new);
    }

    private DownloadResult deliver(Letter found) {
        return switch (documents.read(found.document())) {
            case ReadOutcome.Missing missing -> new DownloadResult.PdfMissing();
            case ReadOutcome.Found read -> Pdf.read(read.pdf(), found.pdfSize(), found.pdfChecksum())
                    .<DownloadResult>map(pdf -> new DownloadResult.Delivered(found, pdf))
                    .orElseGet(DownloadResult.PdfChanged::new);
        };
    }
}
