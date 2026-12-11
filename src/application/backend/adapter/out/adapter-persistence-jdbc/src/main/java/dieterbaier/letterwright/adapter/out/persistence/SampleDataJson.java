package dieterbaier.letterwright.adapter.out.persistence;

import dieterbaier.letterwright.domain.model.DataContext;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stores a data context as JSON text, which every database keeps as a CLOB (ADR-006). A data context holds only texts,
 * lists and maps with text keys; JSON represents exactly these without loss, and the domain checks them again when it
 * restores them.
 */
final class SampleDataJson {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Object>> VALUES = new TypeReference<>() { };

    private SampleDataJson() {
    }

    static String write(DataContext data) {
        return JSON.writeValueAsString(data.values());
    }

    static DataContext read(String json) {
        return DataContext.from(JSON.readValue(json, VALUES));
    }
}
