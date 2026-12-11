package dieterbaier.letterwright.archfixture.adapter.out.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/** Violation: a JPA entity would end up in the host's persistence unit (ADR-006). */
@Entity
public class PersistenceAdapterWithJpa {

    @Id
    private long id;

    public long id() {
        return id;
    }
}
