package io.github.dsheirer.sample;

import io.github.dsheirer.sample.complex.ComplexSamples;
import java.nio.ByteBuffer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * AP-fork (ap-3): a complex sample above full scale is recorded at full scale and not wrapped to the opposite sign
 */
public class ConversionUtilsTest
{
    @Test
    public void complexSamplesAboveFullScaleAreLimited()
    {
        float[] i = {0.5f, 1.2f, -1.2f, 1.0f};
        float[] q = {-0.5f, 2.5f, -3.0f, -1.0f};
        ByteBuffer buffer = ConversionUtils.convertToSigned16BitSamples(new ComplexSamples(i, q, 0L));
        buffer.rewind();
        assertEquals((short)(0.5f * Short.MAX_VALUE), buffer.getShort());
        assertEquals((short)(-0.5f * Short.MAX_VALUE), buffer.getShort());
        assertEquals(Short.MAX_VALUE, buffer.getShort(), "1.2 was recorded as a negative sample");
        assertEquals(Short.MAX_VALUE, buffer.getShort());
        assertEquals((short)-Short.MAX_VALUE, buffer.getShort());
        assertEquals((short)-Short.MAX_VALUE, buffer.getShort());
        assertEquals(Short.MAX_VALUE, buffer.getShort());
        assertEquals((short)-Short.MAX_VALUE, buffer.getShort());
    }
}
