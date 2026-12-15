import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.Test;

class SmokeTest {
    @Test
    void classesPrincipaisCarregam() {
        assertThatCode(() -> {
            Class.forName("Runmas");
            Class.forName("CoordinatorAgent");
        }).doesNotThrowAnyException();
    }
}
