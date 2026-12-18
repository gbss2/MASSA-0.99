package massa.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RsIdTest {
    @Test void aceita() {
        assertThat(RsId.parse("rs429358").id()).isEqualTo(429358L);
        assertThat(RsId.parse(" RS456 ").toString()).isEqualTo("rs456");
        assertThat(RsId.parse("rs99999999999").id()).isEqualTo(99999999999L);
    }
    @Test void rejeita() {
        for (String s : new String[] {null, "", "rs", "xrs9", "123", "rs0", "rs012", "rs1234567890123", "rs12a"}) {
            assertThatThrownBy(() -> RsId.parse(s)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
