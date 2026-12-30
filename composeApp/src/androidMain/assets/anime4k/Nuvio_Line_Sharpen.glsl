//!DESC Nuvio-Line-Sharpen-CAS
//!HOOK MAIN
//!BIND HOOKED
// Fast 5-tap contrast-adaptive line sharpener tailored for anime line art.
// Strengthens crisp ink edges without ringing, halos, or amplifying flat-area noise.
#define NUVIO_SHARPEN_AMOUNT 0.85
#define NUVIO_LINE_DARKEN 0.22
#define NUVIO_NOISE_FLOOR 0.015
#define NUVIO_OVERSHOOT 0.08

float nuvio_luma(vec3 rgb) {
    return dot(rgb, vec3(0.2126, 0.7152, 0.0722));
}

vec4 hook() {
    vec4 center = HOOKED_texOff(vec2(0.0, 0.0));
    float c = nuvio_luma(center.rgb);
    float n = nuvio_luma(HOOKED_texOff(vec2(0.0, -1.0)).rgb);
    float s = nuvio_luma(HOOKED_texOff(vec2(0.0, 1.0)).rgb);
    float w = nuvio_luma(HOOKED_texOff(vec2(-1.0, 0.0)).rgb);
    float e = nuvio_luma(HOOKED_texOff(vec2(1.0, 0.0)).rgb);

    float lo = min(c, min(min(n, s), min(w, e)));
    float hi = max(c, max(max(n, s), max(w, e)));
    float range = hi - lo;

    // Skip flat regions and tiny compression noise to keep playback clean.
    if (range < NUVIO_NOISE_FLOOR) {
        return center;
    }

    // Contrast-adaptive weight: stronger on crisp ink edges, gentler near clipping.
    float amp = clamp(min(lo, 1.0 - hi) / max(hi, 0.001), 0.0, 1.0);
    float edgeWeight = sqrt(amp) * smoothstep(NUVIO_NOISE_FLOOR, 0.14, range);

    float neighborAvg = 0.25 * (n + s + w + e);
    float detail = c - neighborAvg;

    // Gently reinforce dark anime outlines relative to brighter fills.
    float darkLineBoost = detail < 0.0 ? detail * NUVIO_LINE_DARKEN * edgeWeight : 0.0;
    float target = c + (detail * NUVIO_SHARPEN_AMOUNT * edgeWeight) + darkLineBoost;

    // Tight anti-halo clamp so bright outlines never ring or clip.
    float limit = range * NUVIO_OVERSHOOT;
    float sharpened = clamp(target, lo - limit, hi + limit);
    float delta = sharpened - c;

    return vec4(clamp(center.rgb + delta, 0.0, 1.0), center.a);
}
