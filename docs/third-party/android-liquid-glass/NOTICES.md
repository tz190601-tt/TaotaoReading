# NOTICES / Attribution

## Kyant0/AndroidLiquidGlass (the "Backdrop" library)

- Source: https://github.com/Kyant0/AndroidLiquidGlass (default branch `kmp`,
  fetched 2026-12-08)
- License: Apache License, Version 2.0 (full text in `LICENSE` in this folder)
- Copyright 2025 Kyant

### What was ported

The AGSL shaders in `app/src/main/java/com/taotao/wanxiang/glass/GlassShaders.java`
are adapted from the following upstream sources.

- `backdrop/src/commonMain/kotlin/com/kyant/backdrop/internal/Shaders.kt`
  - `RoundedRectSDF` (rounded-rect signed distance field + gradient)
  - `RoundedRectRefractionShaderString` (the "lens" edge-refraction shader)
  - `DefaultHighlightShaderString` (rim highlight shader)

Uniform wiring and parameter defaults follow:

- `backdrop/src/commonMain/kotlin/com/kyant/backdrop/effects/Lens.kt`
  (refractionAmount negated; cornerRadii order
  [topLeft, topRight, bottomRight, bottomLeft])
- `backdrop/src/commonMain/kotlin/com/kyant/backdrop/highlight/HighlightStyle.kt`
  (Default highlight: white, angle 45°, falloff 1, alpha 0.5)
- Effect chain order (blur first, then lens) follows
  `backdrop/src/commonMain/kotlin/com/kyant/backdrop/effects/Blur.kt` and the
  `chain()` semantics in
  `backdrop/src/androidMain/kotlin/com/kyant/backdrop/internal/RenderEffect.kt`.

The original Kotlin sources as fetched are kept in `upstream-Shaders.kt.txt`
for reference.

### What was changed / not ported

- The project modified the highlight shader to limit illumination to the
  rounded rim and added directional shading and a narrow edge glint.

- The library itself is Compose Multiplatform (Kotlin) and was **not** used;
  only the platform-neutral AGSL shader code was ported, driven from plain
  Java via `android.graphics.RuntimeShader` / `RenderEffect`.
- Backdrop capture differs: Compose records the backdrop into a graphics
  layer; the app re-draws the backdrop `View` into the glass view's
  canvas with a window-location translation (see `LiquidGlassView`).
  Consequently the `offset` uniform is (0, 0) and `size` is the glass view's
  own size; no capture padding is used, so blur clamps at the glass rim.
- The dispersion variant (`RoundedRectRefractionWithDispersionShaderString`)
  and the ambient highlight variant were not ported.
