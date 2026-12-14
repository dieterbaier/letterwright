package dieterbaier.letterwright.adapter.out.persistence;

import dieterbaier.letterwright.domain.model.DataContext;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores a data context as JSON text in a CLOB, which every database supports (ADR-006). It holds the sample data of a
 * template version, which must stay traceable after publishing (ADR-022), and the data context of an open snapshot
 * (#146); letters can reuse it (#147).
 *
 * <p>A data context is a tree of any depth, not a fixed set of columns. It holds only texts, lists and maps with text
 * keys; JSON represents exactly these without loss, and the domain checks them again when it restores them.
 */
final class DataContextJson {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Object>> VALUES = new TypeReference<>() { };

    private DataContextJson() {
    }

    static String write(DataContext data) {
        return JSON.writeValueAsString(data.values());
    }

    static DataContext read(String json) {
        return DataContext.from(JSON.readValue(json, VALUES));
    }
}
