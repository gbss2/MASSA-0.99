package massa.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import massa.core.AnnotationValue.Status;
import org.junit.jupiter.api.Test;

class AnnotationValueTest {
    @Test void presente() {
        AnnotationValue v = AnnotationValue.present("BRCA1");
        assertThat(v.status()).isEqualTo(Status.PRESENT);
        assertThat(v.render()).isEqualTo("BRCA1");
    }
    @Test void ausente() {
        assertThat(AnnotationValue.absent().status()).isEqualTo(Status.ABSENT);
        assertThat(AnnotationValue.absent().render()).isEqualTo(".");
    }
    @Test void naoConsultado() {
        assertThat(AnnotationValue.notQueried().status()).isEqualTo(Status.NOT_QUERIED);
        assertThat(AnnotationValue.notQueried().render()).isEqualTo("NQ");
    }
    @Test void erro() {
        AnnotationValue v = AnnotationValue.error("timeout");
        assertThat(v.status()).isEqualTo(Status.ERROR);
        assertThat(v.value()).isEqualTo("timeout");
        assertThat(v.render()).isEqualTo("ERR");
    }
    @Test void rejeicoes() {
        for (String s : new String[] {null, "", "null", "NULL", "NA", "na", "."}) {
            assertThatThrownBy(() -> AnnotationValue.present(s)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new AnnotationValue(Status.PRESENT, null)).isInstanceOf(IllegalArgumentException.class);
    }
}
