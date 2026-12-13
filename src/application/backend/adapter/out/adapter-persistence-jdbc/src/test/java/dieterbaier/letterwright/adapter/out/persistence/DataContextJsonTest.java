package dieterbaier.letterwright.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dieterbaier.letterwright.domain.model.DataContext;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DataContextJsonTest {

    @Test
    void writesTextsListsAndMapsAsJson() {
        DataContext data = DataContext.from(Map.of("b", List.of("1", Map.of("c", "ü")), "a", "x"));

        assertThat(DataContextJson.write(data)).isEqualTo("{\"a\":\"x\",\"b\":[\"1\",{\"c\":\"ü\"}]}");
    }

    @Test
    void readsWhatItWrote() {
        DataContext data = DataContext.from(Map.of("positions", List.of(Map.of("text", "Ölwechsel 🚗"), List.of()),
                "empty", Map.of()));

        assertThat(DataContextJson.read(DataContextJson.write(data))).isEqualTo(data);
    }

    @Test
    void anEmptyDataContextIsAnEmptyObject() {
        assertThat(DataContextJson.write(DataContext.from(Map.of()))).isEqualTo("{}");
        assertThat(DataContextJson.read("{}")).isEqualTo(DataContext.from(Map.of()));
    }

    /** The domain checks the values again: a number is not part of a data context. */
    @Test
    void aValueOutsideTheDataContextIsRejected() {
        assertThatThrownBy(() -> DataContextJson.read("{\"amount\":12}")).isInstanceOf(RuntimeException.class)
                .hasMessageContaining("amount");
    }
}
