package org.iloni.swell.ui.tune

/**
 * The soundstage from above, with the listener near the bottom: a core for the bass, a lobe on either side for the mids, and a
 * thin rim of air around them for the highs. Light that overlaps mixes its colors and never turns white.
 *
 * `uWidth`, `uLow`, `uMid`, `uHigh` and the gains go from 0 to 1, and `uBalance` from -1 to 1.
 */
internal const val SOUNDSTAGE_SHADER = """
uniform float2 uResolution;
uniform float uWidth;
uniform float uBalance;
uniform float uLeftGain;
uniform float uRightGain;
uniform float uLow;
uniform float uMid;
uniform float uHigh;

layout(color) uniform half4 uColorLobes;
layout(color) uniform half4 uColorCore;
layout(color) uniform half4 uColorAir;

// pow() is undefined for a base below 0.
float bell(float x) {
    return exp(-x * x);
}

half4 main(float2 fragCoord) {
    float2 origin = float2(uResolution.x * 0.5, uResolution.y * 0.80);
    float scale = max(min(uResolution.x * 0.48, uResolution.y * 0.72), 1.0);
    float2 uv = (fragCoord - origin) / scale;

    float r = length(uv);
    // 0 is straight ahead, and less is to the left.
    float theta = atan(uv.x, -uv.y + 1e-5);

    // Fades out behind the listener.
    float frontMask = 1.0 - smoothstep(1.50, 2.25, abs(theta));

    float spread = mix(0.28, 1.38, uWidth);
    float tilt = uBalance * 0.35;
    float sigmaTheta = mix(0.26, 0.62, uWidth);

    // The core stays with the listener, whatever the width.
    float core = exp(-(r * r) / (0.045 + uLow * 0.085)) * (0.28 + uLow * 0.65);

    float midR = mix(0.36, 0.50, uWidth) + uMid * 0.22;
    float radialMid = bell((r - midR) / (0.19 + uWidth * 0.06));
    float left = bell((theta + spread - tilt * 0.5) / sigmaTheta) * uLeftGain;
    float right = bell((theta - spread - tilt * 0.5) / sigmaTheta) * uRightGain;
    float lobes = radialMid * (left + right) * frontMask * (0.34 + uMid * 0.72);

    float highR = midR + 0.19 + uHigh * 0.14;
    float radialHigh = bell((r - highR) / (0.085 + uWidth * 0.05));
    float airAngle = bell((theta - tilt * 0.4) / (spread + 0.45));
    float airGain = mix(uLeftGain, uRightGain, smoothstep(-1.0, 1.0, theta));
    float air = radialHigh * airAngle * airGain * frontMask
              * (0.10 + uHigh * 0.55) * (0.45 + 0.55 * uWidth);

    float total = core + lobes + air;
    half3 rgb = (uColorCore.rgb * half(core)
               + uColorLobes.rgb * half(lobes)
               + uColorAir.rgb * half(air)) * half(1.0 / (total + 1e-4));

    // The noise is as small as one step of the screen's colors, and hides the bands that those would make.
    float noise = (fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453) - 0.5) / 255.0;
    float alpha = clamp((1.0 - exp(-total * 1.15)) * 0.90 + noise, 0.0, 1.0);
    return half4(rgb * half(alpha), half(alpha));
}
"""
