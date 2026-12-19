package me.leaver.rexpocket.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TextSizeTest {
    @Test fun systemLeavesThePhonesFontScaleAlone() {
        assertEquals(1.3f, TextSize.System.fontScale(1.3f), 0f)
    }

    @Test fun aStepMultipliesThePhonesFontScale() {
        assertEquals(0.85f, TextSize.Percent85.fontScale(1f), 1e-6f)
        assertEquals(1.5f, TextSize.Percent150.fontScale(1f), 1e-6f)
        assertEquals(1.495f, TextSize.Percent130.fontScale(1.15f), 1e-6f)
    }

    @Test fun aStepGoesNoFurtherThanAndroidDoes() {
        assertEquals(2f, TextSize.Percent150.fontScale(1.5f), 0f)
        // A phone already past it is left as it is, or scaled down by a smaller step.
        assertEquals(2.2f, TextSize.Percent150.fontScale(2.2f), 0f)
        assertEquals(1.87f, TextSize.Percent85.fontScale(2.2f), 1e-6f)
    }
}
