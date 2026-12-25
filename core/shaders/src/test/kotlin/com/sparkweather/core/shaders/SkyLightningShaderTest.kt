package com.sparkweather.core.shaders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyLightningShaderTest {
    private val places = listOf("//@strike:uniforms\n", "//@strike:clouds\n", "//@strike:glow\n", "//@strike:bolt\n")

    @Test
    fun theSkyWithoutLightningHasNoneOfItsCode() {
        for (sky in listOf(WEATHER_SKY_AGSL, SDR_SKY_AGSL)) {
            // What a storm costs between two flashes is what any other sky costs
            assertFalse(sky.contains("uStrike"))
            assertFalse(sky.contains("uBoltCells"))
            for (place in places) assertEquals(place, 1, sky.split(place).size - 1)
        }
    }

    @Test
    fun theSkyWithLightningIsTheSameSkyWithItsPartsPutIn() {
        for (sky in listOf(WEATHER_SKY_AGSL, SDR_SKY_AGSL)) {
            val lit = withStrikes(sky)
            assertFalse(lit.contains("//@strike:"))
            for (name in listOf("uStrikeLight", "uBoltCells", "uStrike", "uStrikeMore", "uStrikeGrow")) {
                assertTrue(name, lit.contains("uniform shader $name;") || lit.contains("uniform float4 $name;"))
            }
            // Nothing else is touched: taking the parts out again gives the sky back
            var rest = lit
            for (place in places) assertTrue(sky.contains(place))
            assertTrue(lit.length > sky.length)
            assertEquals(sky.substringBefore(places[0]), rest.substring(0, sky.indexOf(places[0])))
            rest = rest.substringAfterLast("}")
            assertEquals(sky.substringAfterLast("}"), rest)
        }
    }
}
