package dieterbaier.letterwright.adapter.in.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Bridge to {@code features/letters/check-document-reference-via-api.feature}: one test per scenario, named after the
 * scenario title. The use case is a fake; the {@link FakeTransactionManager} manages the transactions.
 */
class ApiCheckDocumentReferenceTest {

    private static final String KEY = "dms/4711-1";

    private final FakeTransactionManager transactions = new FakeTransactionManager();
    private final UseCase useCase = new UseCase(transactions);
    private final ApiCheckDocumentReference api = new ApiCheckDocumentReference(useCase, transactions);
    private final TransactionTemplate host = new TransactionTemplate(transactions);

    @ParameterizedTest(name = "{0}")
    @ValueSource(booleans = {true, false})
    void theHostReceivesTheAnswerOfTheUseCase(boolean referenced) {
        useCase.answer = () -> referenced;

        assertThat(api.isReferenced(KEY)).isEqualTo(referenced);
        assertThat(useCase.invocations).containsExactly(new DocumentReference(KEY));
    }

    @Test
    void theQueryJoinsTheHostsTransaction() {
        host.executeWithoutResult(status -> api.isReferenced(KEY));

        assertThat(transactions.ranAtInvocation).as("in the host's transaction").isTrue();
        assertThat(transactions.openedAtInvocation).as("no further transaction").isEqualTo(1);
        assertThat(transactions.opened).isEqualTo(1);
        assertThat(transactions.committed).isEqualTo(1);
    }

    @Test
    void withoutAHostTransactionTheQueryOpensItsOwn() {
        api.isReferenced(KEY);

        assertThat(transactions.ranAtInvocation).isTrue();
        assertThat(transactions.opened).isEqualTo(1);
        assertThat(transactions.committed).isEqualTo(1);
        assertThat(transactions.rolledBack).isZero();
    }

    @Test
    void aTechnicalErrorIsNeverAnAnswerAndRollsBackTheHostsTransaction() {
        useCase.answer = () -> {
            throw new IllegalStateException("database unavailable");
        };
        List<RuntimeException> errorAtHost = new ArrayList<>();

        // The host catches the error and tries to commit anyway.
        assertThatThrownBy(() -> host.executeWithoutResult(status -> {
            try {
                api.isReferenced(KEY);
            } catch (IllegalStateException error) {
                errorAtHost.add(error);
            }
        })).isInstanceOf(UnexpectedRollbackException.class);

        assertThat(errorAtHost).singleElement().extracting(Throwable::getMessage)
                .isEqualTo("database unavailable");
        assertThat(transactions.committed).isZero();
        assertThat(transactions.rolledBack).isEqualTo(1);
    }

    @Test
    void anEmptyKeyIsACallerError() {
        List<RuntimeException> errorAtHost = new ArrayList<>();

        // The host catches the error and tries to commit anyway.
        assertThatThrownBy(() -> host.executeWithoutResult(status -> {
            try {
                api.isReferenced(" ");
            } catch (IllegalArgumentException error) {
                errorAtHost.add(error);
            }
        })).isInstanceOf(UnexpectedRollbackException.class);

        assertThat(errorAtHost).singleElement().extracting(Throwable::getMessage).asString()
                .contains("DocumentReference");
        assertThat(useCase.invocations).isEmpty();
        assertThat(transactions.rollbackOnly).isTrue();
        assertThat(transactions.committed).isZero();
        assertThat(transactions.rolledBack).isEqualTo(1);
    }

    /** Fake of the inbound port; records the calls and whether a transaction was running at the time. */
    private static final class UseCase implements dieterbaier.letterwright.usecases.in.CheckDocumentReference {

        private final FakeTransactionManager transactions;
        final List<DocumentReference> invocations = new ArrayList<>();
        Supplier<Boolean> answer = () -> true;

        UseCase(FakeTransactionManager transactions) {
            this.transactions = transactions;
        }

        @Override
        public boolean isReferenced(DocumentReference document) {
            invocations.add(document);
            transactions.recordInvocation();
            return answer.get();
        }
    }
}
