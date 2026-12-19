package com.trustdesk.api.docservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class VectorCodecTest {

    @Test
    void roundTripKeepsEveryValueExactly() {
        float[] vector = {0.1f, -0.25f, 1e-7f, Float.MIN_VALUE, -1f};

        byte[] bytes = VectorCodec.toBytes(vector);

        assertThat(bytes).hasSize(vector.length * 4);
        assertThat(VectorCodec.fromBytes(bytes)).containsExactly(vector);
    }

    @Test
    void usesLittleEndianFloat32() {
        // 1.0f = 0x3F800000 -> little-endian: 00 00 80 3F
        assertThat(VectorCodec.toBytes(new float[] {1f})).containsExactly(0x00, 0x00, 0x80, 0x3F);
    }

    @Test
    void rejectsBytesThatAreNotAWholeNumberOfFloats() {
        assertThatThrownBy(() -> VectorCodec.fromBytes(new byte[] {1, 2, 3}))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
