package dieterbaier.letterwright.adapter.in.api;

import dieterbaier.letterwright.api.CheckDocumentReference;
import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Checks via the use case {@code CheckDocumentReference} in the host's transaction (ADR-023, ADR-025). Joining it lets
 * the host see the letters its own transaction has saved but not yet committed. The transaction is controlled as in
 * {@link ApiSaveLetter}; the key becomes a domain type only inside it.
 */
public final class ApiCheckDocumentReference implements CheckDocumentReference {

    private final dieterbaier.letterwright.usecases.in.CheckDocumentReference useCase;
    private final TransactionTemplate transaction;

    public ApiCheckDocumentReference(dieterbaier.letterwright.usecases.in.CheckDocumentReference useCase,
            PlatformTransactionManager transactions) {
        this.useCase = useCase;
        this.transaction = new TransactionTemplate(transactions);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.transaction.setReadOnly(true);
    }

    @Override
    public boolean isReferenced(String documentKey) {
        // Unboxed, not compared: a missing answer must fail and must never become "not referenced".
        return transaction.execute(status -> useCase.isReferenced(new DocumentReference(documentKey)));
    }
}
