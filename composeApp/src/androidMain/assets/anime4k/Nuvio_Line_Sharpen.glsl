//!DESC Nuvio-Line-Sharpen-CAS
//!HOOK MAIN
//!BIND HOOKED
// Fast 5-tap contrast-adaptive line sharpener tuned for anime line art.
// Delivers visibly crisp, dark ink outlines without lag, halos, or flat-area noise.
#define NUVIO_SHARPEN_AMOUNT 2.15
#define NUVIO_LINE_DARKEN 0.55
#define NUVIO_NOISE_FLOOR 0.008
#define NUVIO_EDGE_FULL 0.08
#define NUVIO_OVERSHOOT 0.18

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

    // Skip completely flat regions and tiny compression noise.
    if (range < NUVIO_NOISE_FLOOR) {
        return center;
    }

    // Ramp quickly on real anime edges so compressed 720p/1080p lines pop clearly.
    float edgeMask = smoothstep(NUVIO_NOISE_FLOOR, NUVIO_EDGE_FULL, range);
    float amp = clamp(min(lo, 1.0 - hi) / max(hi, 0.001), 0.15, 1.0);
    float weight = edgeMask * mix(0.65, 1.0, sqrt(amp));

    float neighborAvg = 0.25 * (n + s + w + e);
    float detail = c - neighborAvg;

    // Strongly reinforce dark ink outlines relative to surrounding fills.
    float darkLineBoost = detail < 0.0 ? detail * NUVIO_LINE_DARKEN * edgeMask : 0.0;
    float target = c + (detail * NUVIO_SHARPEN_AMOUNT * weight) + darkLineBoost;

    // Controlled anti-halo clamp keeps lines crisp without white ringing.
    float limit = range * NUVIO_OVERSHOOT;
    float sharpened = clamp(target, lo - limit, hi + limit);
    float delta = sharpened - c;

    return vec4(clamp(center.rgb + delta, 0.0, 1.0), center.a);
}
