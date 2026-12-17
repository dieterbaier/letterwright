package dieterbaier.letterwright.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SearchHashTest {

    @Test
    void isTheSha256OfThePartsWithTheirLengthInFront() {
        // printf '8:Customer4:4711' | shasum -a 256
        assertThat(SearchHash.of("Customer", "4711"))
                .isEqualTo("27a789899571ca15425820ab1d6e42d76dc421d0a19a993162c8d465f05b2dcb");
    }

    @Test
    void theSameCharactersSplitDifferentlyGiveAnotherHash() {
        assertThat(SearchHash.of("ab", "c")).isNotEqualTo(SearchHash.of("a", "bc"));
        assertThat(SearchHash.of("abc")).isNotEqualTo(SearchHash.of("ab", "c"));
    }

    @Test
    void countsTheLengthInBytesNotInCharacters() {
        // "ä" is one character but two bytes in UTF-8: printf '2:ä' | shasum -a 256
        assertThat(SearchHash.of("ä"))
                .isEqualTo("7a6db0ce95b55a8767f115010bcfbf24f8f61ab2bcab8358a763f0b2018b12f5");
    }
}
