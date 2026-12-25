package com.sparkweather.core.shaders

/** The sky reaches this at most where lightning lights it: the lightest tone, dithered with the next. */
private const val STRIKE_PEAK = 0.86f

/**
 * In HDR the cloud right at the channel passes white too: this share of the channel's light above
 * white where the cloud is lit fully, and nothing where it is lit less than [STRIKE_GLOW_FROM], so
 * that it stays a core around the channel and white text elsewhere stays the brightest thing near it.
 */
private const val STRIKE_CLOUD_EMISSION = 0.55f
private const val STRIKE_GLOW_FROM = 0.5f

/** The leader's newest step is this much brighter than the channel it leaves behind. */
private const val STRIKE_TIP = 2.3f

private const val STRIKE_UNIFORMS_AGSL = """uniform shader uStrikeLight;   // CloudScatter.map: r light in the clouds, g glow of the air, as square roots
uniform shader uBoltCells;     // BoltRaster: r light, g when the leader comes by, b how long it glows on and when the stroke comes by
uniform float4 uStrike;        // StrikeMoment: light of the clouds; first stroke; later strokes; how far the leader is
uniform float4 uStrikeMore;    // light of the leader; 1 with a channel to draw; columns and rows of uStrikeLight
uniform float4 uStrikeGrow;    // the leader's last step; how far up the return stroke is; how far down the leader's light reaches
"""

/** Before the palette: the light is added to the sky's brightness, so it is dithered with everything else. */
private const val STRIKE_CLOUDS_AGSL = """float strikeLit = 0.0;
    if (uStrike.x > 0.0) {
        half4 scattered = uStrikeLight.eval(uv * uStrikeMore.zw);
        float inCloud = float(scattered.r) * float(scattered.r) * dens;
        float inAir = float(scattered.g) * float(scattered.g);
        // While the leader is on its way, only the cloud it has passed glows
        float reached = clamp((uStrikeGrow.z - uv.y) * 9.0 + 1.0, 0.0, 1.0);
        strikeLit = uStrike.x * reached * min(inCloud + inAir, 1.0);
        // Towards the lightest tone and never past it: the brightest cloud keeps its shape
        skyLum += strikeLit * max($STRIKE_PEAK - skyLum, 0.0);
    }
"""

private const val STRIKE_GLOW_AGSL = """col = emit(col, 1.0 + (uEmission.w - 1.0) * $STRIKE_CLOUD_EMISSION * smoothstep($STRIKE_GLOW_FROM, 1.0, strikeLit));
"""

private const val STRIKE_BOLT_AGSL = """if (uStrikeMore.y > 0.5) {
        half4 bolt = uBoltCells.eval(cell + 0.5);
        float level = float(bolt.r);
        if (level > 0.0) {
            float both = floor(float(bolt.b) * 255.0 + 0.5);
            float keeps = floor(both / 16.0) / 15.0;
            float struckAt = (both - 16.0 * floor(both / 16.0)) / 15.0 * ${BoltRaster.STRUCK_SPAN};
            // The first stroke lights every branch, and goes out from their tips inwards
            float cut = (1.0 - keeps) * 0.85;
            float lit = clamp((uStrike.y - cut) / (1.0 - cut), 0.0, 1.0);
            // Later strokes run down the channel alone
            lit = max(lit, uStrike.z * step(${BoltRaster.CHANNEL_KEEPS}, keeps));
            // The stroke races up from the ground: nothing of it where it has not come by yet
            lit *= step(struckAt, uStrikeGrow.y);
            // Before it, the leader finds its way down in steps: faint, its newest step brighter.
            // Each cell knows when the leader reaches it, so a branch is never there before its fork
            float behind = uStrike.w - float(bolt.g);
            if (behind >= 0.0) lit = max(lit, uStrikeMore.x * (behind < uStrikeGrow.x ? $STRIKE_TIP : 1.0));
            // Stepped tones through the matrix: a fading channel breaks up into beads
            float tone = min(floor(level * min(lit, 1.0) * 4.0 + bayer8(cell)) * 0.25, 1.0);
            col = mix(col, mix(float3(0.72, 0.80, 1.0), float3(0.97, 0.99, 1.0), tone), tone);
            // Above white by the current: the channel's core takes all there is, a branch far less
            col = emit(col, mix(1.0, uEmission.w, tone * tone));
        }
    }
"""

/**
 * Lightning's part of the sky shader. It is put into a second copy of the sky, [withStrikes], which
 * is drawn only while something is lit: a phone's GPU pays for a longer shader even where a branch
 * skips it, and a storm between two flashes must cost what any other sky does.
 *
 * Nothing of the light is worked out here. The clouds' light comes from [CloudScatter]'s map and
 * the channel from [BoltRaster]'s cells, both made once per strike; the shader multiplies by the
 * cloud's own density at each cell, which with the Bayer matrix brings the detail back, and by the
 * stroke's brightness in time ([StrikeMoment]), a plain factor.
 */
internal fun withStrikes(sky: String): String = sky
    .replace("//@strike:uniforms\n", STRIKE_UNIFORMS_AGSL)
    .replace("//@strike:clouds\n", STRIKE_CLOUDS_AGSL)
    .replace("//@strike:glow\n", STRIKE_GLOW_AGSL)
    .replace("//@strike:bolt\n", STRIKE_BOLT_AGSL)
