# OBSCURA DESIGN SYSTEM & STYLE GUIDE (2026)
## The Obsidian Cyber-Vault: High-Density Tactile Privacy Architecture

---

## 1. Executive Summary & Design Identity

**Obscura** is an ultra-secure, zero-knowledge private photo and media gallery for Android. Its mission is to deliver military-grade media protection without compromising speed, aesthetic elegance, or tactile satisfaction.

### 1.1 The Design Philosophy: "Obsidian Cyber-Vault"
Traditional gallery apps treat photos as passive consumer media floating on white canvas or washed-out grey dark modes. Security apps, conversely, often feel like clunky, utilitarian enterprise software or kitschy "spy gadgets."

Obscura repudiates both extremes. It embodies the concept of the **Obsidian Cyber-Vault**:
- **Monolithic Solidity**: Pitch OLED black (`#000000`) canvas that turns the smartphone hardware into a seamless monolith of dark glass. Pixels turn completely off, merging the screen bezel with the active UI.
- **Milled Titanium & Specular Light**: Elevation is not rendered with fuzzy, muddy drop-shadows. Instead, elevation is communicated through subtle **luminosity tiers** (`#000000` → `#08090B` → `#13161C` → `#1E2228`) and **directional 1px specular highlights** (`rgba(255,255,255,0.08)` along top edges, simulating ambient light hitting a chamfered crystal or cold metal slab).
- **Mechanical Tactility**: Every interaction evokes high-precision hardware—from the weighted resistance of a safe dial, to the crisp micro-click of a mechanical keyboard switch, to the heavy magnetic latching of a vault door.
- **Architectural Density**: Extreme respect for screen real estate. Information is compact, legible, and confident. Zero wasted empty margins or cartoonish spacing.

---

## 2. 2026 Mobile UX Trends & Benchmark Influences

Obscura synthesizes the most acclaimed mobile product design philosophies of 2026:

| Benchmark Reference | Core Influence on Obscura | Specific Design Pattern in Obscura |
| :--- | :--- | :--- |
| **Linear** | Monastic typographic discipline, keyboard/gesture density, zero decorative noise. | Monospace cryptographic badges, razor-thin 1px dividers, tabular numerical alignments for EXIF data and hashes. |
| **Raycast** | Instantaneous responsiveness, tactile command palette, micro-status telemetry. | Decrypted RAM buffer indicators, zero-lag quick actions, and hardware-accelerated search. |
| **Arc (The Browser Co.)** | Tactile gesture sheets, fluid glass sheets, pinch-to-peek interactions. | Pinch-to-inspect media peek, dynamic spring-driven drawer expansions, edge-to-edge canvas immersion. |
| **Nothing OS** | Monochromatic minimalism punctured by deliberate phosphor indicators, dot-matrix telemetry. | Uncluttered obsidian surface accented exclusively by Cyber Emerald (`#00F0A0`), Phosphor Amber (`#FFB236`), and Thermal Crimson (`#FF3B56`). |
| **Halide (Lux)** | Pro-camera mechanical rotary dials, tactile haptic detents, raw sensor readouts. | Granular haptic feedback when scrubbing media timelines, PIN tumbler ticks, and camera RAW encryption states. |
| **Cron / Notion Calendar**| Razor-sharp micro-borders, ultra-clean neo-grotesque type, effortless micro-animations. | Perfectly calibrated 8dp/4dp spatial baseline, subtle card boundaries, zero visual bloat. |
| **Material 3 Expressive** | Dynamic shape morphing, organic spring physics, predictive back transitions. | Continuous-curvature squircle containers, velocity-matched drag-to-dismiss, and fluid shared-element photo reveals. |

---

## 3. Anti-Patterns to Avoid: The "De-AI-fying" Protocol

Generic, AI-generated prototypes of 2024–2026 share unmistakable aesthetic vices that immediately signal a cheap, template-driven product. Obscura systematically eliminates every one:

```
[ GENERIC AI CLICHÉ ]                       [ OBSCURA BESPOKE EXECUTION ]
✖ Violet-to-Cyan Gradients            ───>   ✔ Solid Obsidian Surfaces & High-Contrast Phosphor Accents
✖ Centered Cards with 24dp Margins    ───>   ✔ Architectural Edge-to-Edge Media Grid with 2dp Micro-Gutters
✖ 999dp Bubbly Pill Buttons           ───>   ✔ Continuous-Curvature Squircles (14dp/18dp/24dp) with Top Specular Rim
✖ Default Roboto/Inter Regular        ───>   ✔ Neo-Grotesque Titles (-0.025em tracking) + Precision Tabular Monospace
✖ 3D Clay Clipart Safes / Locks       ───>   ✔ Real-time Cipher Telemetry, Technical Wireframes & Hash Matrices
✖ Weightless, Lifeless Clicks         ───>   ✔ Dual-Phase Haptic Impulses & Damped Spring Physics (120Hz/144Hz)
```

### Detailed De-AI Rules:
1. **Never use generic blue/purple linear gradients on buttons**: All interactive keycaps and CTAs are physical, solid obsidian or cyber emerald surfaces with a 1px specular top highlight and mechanical press displacement.
2. **Never center-align cards with huge empty margins**: Screen real estate is sacred. Use full-bleed media layouts, compact contextual sheets, and edge-to-edge lists.
3. **Never overuse pill shapes for non-badge elements**: High-tier security demands structured geometry. Obscura uses calibrated superellipses/squircles (`cornerSmoothing = 0.6`) instead of generic capsule bubbles.
4. **Eliminate generic vector clip-art**: Zero smiling cartoon shields, zero 3D plastic padlocks. When a vault is locked, display active cryptographic parameters (`AES-256-GCM / PBKDF2-HMAC-SHA512`) and subtle animated geometric perimeter vectors.
5. **No floating drop-shadows on dark canvas**: Drop shadows on black OLED create dirty grey halos. Obscura creates visual hierarchy purely through luminosity steps and 1px borders.

---

## 4. Color Architecture & Palette Specifications

Obscura is engineered for OLED screens, achieving infinite contrast ratio while protecting night-adapted vision and cutting power consumption.

```mermaid
graph LR
    OLED["OLED Pure Black (#000000)"] --> Ground["Obsidian Base (#08090B)"]
    Ground --> Low["Recessed Slabs (#0D0F13)"]
    Low --> Standard["Container (#16191F)"]
    Standard --> High["Elevated Dialogs (#202530)"]
    High --> Highest["Floating Glass (#2A313E)"]
```

### 4.1 Surface Luminosity Tokens

| Token Name | Hex Code | Luminance | Purpose / Usage |
| :--- | :--- | :--- | :--- |
| `CanvasBackground` | `#000000` | 0% | Fullscreen media canvas, zero-power OLED base, system bar background. |
| `SurfaceObsidian` | `#08090B` | 3% | Base screen background behind lists and non-fullscreen views. |
| `SurfaceContainerLowest` | `#0D0F13` | 5% | Recessed input slots, inactive keycap beds, search wells. |
| `SurfaceContainerLow` | `#13161C` | 8% | Album card body, secondary group containers. |
| `SurfaceContainer` | `#191D24` | 11% | Standard card surfaces, contextual sheets, dialog backgrounds. |
| `SurfaceContainerHigh` | `#212630` | 15% | Elevated menus, active keycap press states, popover menus. |
| `SurfaceContainerHighest`| `#2A303D` | 19% | Floating bottom pill toolbar, top app bar during scroll. |

### 4.2 Specular Border Tokens

| Token Name | RGBA / Hex | Stroke | Purpose |
| :--- | :--- | :--- | :--- |
| `BorderSubsurface` | `#1E232B` | 1.0dp | Inactive, subtle edge boundary separating dark panels. |
| `BorderSpecularTop` | `rgba(255, 255, 255, 0.08)` | 1.0dp | Directional top-down ambient light rim across cards and keys. |
| `BorderActive` | `rgba(0, 240, 160, 0.45)` | 1.5dp | Selected photo, active keypad focus, or authenticated state. |
| `BorderDanger` | `rgba(255, 59, 86, 0.50)` | 1.5dp | Duress mode, shred confirmation, or tamper detection. |

### 4.3 High-Contrast Functional Semantic Accents

```
CYBER EMERALD  ──  #00F0A0  (Active encryption, key verified, biometric pass, safe state)
PHOSPHOR AMBER ──  #FFB236  (Ephemeral decryption in RAM, pending wipe, zero-knowledge sync)
THERMAL CRIMSON──  #FF3B56  (Cryptographic shred, tamper trigger, failed authentication)
TITANIUM SMOKE ──  #F0F3F8  (High-emphasis typography, primary icons, 95% contrast)
```

| Semantic Role | Token | Hex | On-Color | Container | On-Container |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Primary (Security)** | `CyberEmerald` | `#00F0A0` | `#003822` | `#005234` | `#66FFC2` |
| **Secondary (Warning)**| `PhosphorAmber`| `#FFB236` | `#452B00` | `#633F00` | `#FFDDB3` |
| **Error (Destruction)** | `ThermalCrimson`| `#FF3B56` | `#4B000E` | `#680016` | `#FFB3BC` |
| **Neutral Primary** | `TitaniumWhite` | `#F0F3F8` | `#08090B` | `#1E2228` | `#D6DDE7` |
| **Neutral Secondary** | `TitaniumMuted`| `#9BA3AF` | `#0D0F13` | `#16191E` | `#828B99` |
| **Neutral Cryptographic**| `CryptoMuted`| `#586272` | `#08090B` | `#0F1115` | `#464E5B` |

---

## 5. Typographic Hierarchy & Dual-Engine Font Pairings

Obscura uses a deliberate **Dual-Engine Typographic System**:
1. **Primary Editorial / UI Font**: **Plus Jakarta Sans** (or **Cabinet Grotesk**)
   - Characteristics: Clean geometric Neo-Grotesque, deep ink-traps in bold weights, modern apertures, tight negative letterspacing for headlines.
2. **Cryptographic & Technical Font**: **JetBrains Mono** (or **CommitMono**)
   - Characteristics: Tabular numerals (`tnum`), zero-width slashes, tall x-height, dedicated to cipher suites, SHA-256 hashes, EXIF parameters, timestamps, byte counters, and PIN digits.

### 5.1 Typography Scale Matrix

| Scale | Font Family | Size (sp) | Weight | Line Height | Tracking | Purpose |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **Display Large** | Neo-Grotesque | 44sp | 800 (ExtraBold)| 52sp | -0.03em | Splash / Master Vault unlock title |
| **Display Medium**| Monospace | 34sp | 700 (Bold) | 42sp | -0.02em | PIN entry display, scramble feedback |
| **Headline Large** | Neo-Grotesque | 28sp | 700 (Bold) | 36sp | -0.025em| Vault screen titles, Album names |
| **Headline Medium**| Neo-Grotesque | 22sp | 600 (SemiBold)| 28sp | -0.015em| Section headers, sheet titles |
| **Title Large** | Neo-Grotesque | 18sp | 600 (SemiBold)| 24sp | -0.01em | Modal dialog headers, card headers |
| **Title Medium** | Monospace | 16sp | 600 (SemiBold)| 22sp | 0.0em | Keypad number labels (0–9) |
| **Body Large** | Neo-Grotesque | 15sp | 400 (Regular) | 22sp | 0.0em | Explanatory text, settings copy |
| **Body Medium** | Neo-Grotesque | 13sp | 400 (Regular) | 18sp | +0.01em | Photo captions, modal instructions |
| **Label Large** | Neo-Grotesque | 13sp | 600 (SemiBold)| 18sp | +0.02em | Tactile button action labels |
| **Label Medium** | Monospace | 11sp | 500 (Medium) | 15sp | +0.04em | EXIF metadata tags, AES badges |
| **Label Small** | Monospace | 10sp | 500 (Medium) | 14sp | +0.06em | Decrypted in-memory status pill |

---

## 6. Spatial Layout & Architecture

### 6.1 Strict 8dp Baseline Grid with 2dp Micro-Gutters
- **8dp Base Unit**: All container paddings, sheet margins, and section dividers align to multiples of 8dp (8, 16, 24, 32).
- **4dp Micro-Alignment**: Used exclusively for icon-to-text spacing, chip padding, and indicator dot offsets.
- **2dp Media Micro-Gutters**: Photos in the gallery grid are separated by a razor-thin **2dp** black gap (never chunky 12-16dp gaps). This maximizes photo preview area and gives an architectural contact-sheet appearance.

### 6.2 Edge-to-Edge System Bar Handling (Android 15+ SDK 35)
- **Zero Opaque System Bars**: Status bar and 3-button / gesture navigation bar are completely transparent (`WindowInsets.safeDrawing`).
- **Scroll Underneath**: Lists and grids scroll seamlessly beneath the translucent status bar and floating bottom toolbar.
- **Interactive Insets**: Text input dialogs and PIN pads dynamically respond to `WindowInsets.ime` with smooth spring transitions so keyboards never obscure inputs.

### 6.3 Adaptive Window Size Classes (Phones, Foldables, Tablets)

```mermaid
flowchart TD
    W{"Window Width Class"}
    W -->|< 600dp (Compact)| C["Single Column + Bottom Floating Pill Bar"]
    W -->|600-840dp (Medium/Foldable)| M["Side Navigation Rail + 4-Column Grid"]
    W -->|> 840dp (Expanded/Tablet)| E["Permanent Left Navigation Rail + Dual-Pane Split (Album List | Media Grid)"]
```

---

## 7. Tactile Component Design Specifications

### 7.1 Tactile Keypad (`VaultKeypad`)
The gateway to Obscura. Designed to evoke a physical milled-titanium vault tumbler:
- **Geometry**: 3×4 grid in the natural bottom thumb zone. 72×72dp squircle keys (`18dp` corner radius).
- **Scramble Mode**: Optional one-tap toggle that scrambles digit positions (`0-9`) randomly across keys. Prevents shoulder-surfing and touchscreen oily-smudge reconstruction attacks.
- **Physical Press Physics**:
  - Touch Down: Key scales down to `0.94x`, background illuminates from `#0D0F13` to `#212630` with a 1px Cyber Emerald specular rim.
  - Haptic: Instantaneous crisp mechanical micro-tick (`PRIMITIVE_CLICK`, 12ms amplitude).
  - Touch Up: Spring release (`stiffness = 800f, damping = 1.0f`) with zero overshoot.
- **PIN Dot Matrix**:
  - 4 to 6 hollow obsidian rings (`12dp` diameter, 2dp stroke).
  - On digit entry: Ring fills with Cyber Emerald (`#00F0A0`), expands momentarily to `1.15x` and snaps back.
  - On error: The entire row shakes horizontally (4 harmonic oscillations, 240ms duration) while turning Thermal Crimson (`#FF3B56`), accompanied by triple buzz haptic feedback.

### 7.2 Media Grid (`VaultMediaGrid`)
- **Aspect Ratio**: 1:1 square thumbnails or dynamic masonry.
- **Micro-Gutters**: Flush 2dp gap between cells.
- **Encrypted Pill Overlay**: Micro-badge in the top-right corner of each thumbnail (`10sp` Monospace lock icon or `GCM` indicator) with 60% translucent black backing.
- **Pinch-to-Zoom Density**:
  - 2 columns (Large inspection mode)
  - 3 columns (Standard phone gallery default)
  - 4 columns (Compact mode)
  - 6 columns (Micro-mosaic overview)
  - Crossing column thresholds fires a subtle haptic detent tick.

### 7.3 Album Vault Cards (`AlbumVaultCard`)
- **Container**: 16dp squircle with `SurfaceContainerLow` (`#13161C`) background, frosted glass blur, and 1px top specular border.
- **Cover Mosaic**: 2×2 miniature thumbnail preview of the most recently encrypted media inside that vault.
- **Security Telemetry**:
  - Vault Name in Neo-Grotesque SemiBold.
  - Subtitle badge: `AES-256-GCM • 142 ITEMS • 1.84 GB` in Monospace.
  - Encryption Status Dot: Glowing green dot (`#00F0A0`) indicating all local contents are hardware-keystore encrypted.

### 7.4 Fullscreen Immersive Viewer (`VaultFullscreenViewer`)
- **Pure OLED Immersion**: UI chrome is 100% invisible upon opening. Photos float against `#000000`.
- **Single-Tap HUD Reveal**: Tapping once smoothly reveals top metadata pill and bottom floating toolbar with damped spring animation (`300ms`).
- **Interactive Drag-to-Dismiss**:
  - Dragging down translates the image following finger movement with 1:1 fidelity.
  - As drag distance increases:
    - Image scales down smoothly from `1.0x` to `0.75x`.
    - Corner radius morphs from `0dp` to `24dp` squircle.
    - Background black alpha interpolates from `1.0f` down to `0.0f`, revealing the gallery grid below.
  - Flinging or releasing beyond 120dp triggers velocity-matched spring return to the thumbnail's original grid rect (Shared Element Transition).
  - Releasing under threshold springs back to fullscreen with organic bounce.

### 7.5 Floating Vault Toolbar (`FloatingVaultToolbar`)
- **Position**: Floating 16dp above the bottom navigation inset, centered horizontally.
- **Dimensions**: `56dp` height, continuous squircle pill (`28dp` radius).
- **Surface**: Frosted obsidian glass (`SurfaceContainerHighest` `#2A303D` at 82% alpha with 24dp hardware blur and 1px specular white top border).
- **Core Actions**:
  1. `Decrypted Export`: Safely decrypts selected item to Android MediaStore.
  2. `Vault Migrate`: Relocate to an alternate isolated vault partition.
  3. `Steganography`: Conceal encrypted payload within harmless decoy image.
  4. `Cryptographic Shred`: Thermal Crimson button for DoD 5220.22-M zero-overwrite wipe.
  5. `EXIF Inspector`: Reveal and strip camera telemetry, GPS coordinates, and device serials.

### 7.6 Decrypted Metadata Pill (`DecryptedMetadataPill`)
- **Appearance**: Floating capsule (`#0D0F13` with 1px `#2A303D` border).
- **Telemetry**:
  - Animated pulsing LED: Cyber Emerald `#00F0A0` breathing with a 2400ms sinusoidal pulse.
  - Monospace text: `RAM DECRYPTED • ZERO-DISK LEAK • AES-GCM`.

---

## 8. Motion, Physics & Haptic Choreography

### 8.1 120Hz/144Hz Damped Spring Physics

Obscura bans linear transitions and robotic cubic-bezier easings. All interactive motion is driven by physical spring simulations:

```kotlin
// High-tactility mechanical snap (Keypad press, toggle switch)
val KeypadSnapSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy, // 1.0f: instantaneous mechanical snap
    stiffness = Spring.StiffnessHigh            // 800f: rapid return
)

// Organic fluid gesture (Drag-to-dismiss, sheet pull)
val GestureFluidSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioLowBouncy, // 0.75f: organic slight overshoot
    stiffness = Spring.StiffnessMediumLow       // 400f: natural inertia
)

// Shared Element Expand (Thumbnail to Fullscreen)
val ContainerTransformSpring = spring<Float>(
    dampingRatio = 0.82f,
    stiffness = 380f
)
```

### 8.2 Tactile Haptic Choreography Matrix (Android API 31+)

Using `Vibrator` and `VibrationEffect.Composition`:

| Event | Haptic Primitive | Composition Pattern | Tactile Perception |
| :--- | :--- | :--- | :--- |
| **Keypad Digit Press** | `PRIMITIVE_CLICK` | 1× Click (Scale 0.65) | Sharp mechanical micro-switch actuation. |
| **Keypad Scramble** | `PRIMITIVE_SPIN` + `PRIMITIVE_TICK` | Spin (0.4) → Tick (0.7) | Analog safe dial rotating and settling. |
| **Vault Unlock Success** | `PRIMITIVE_SLOW_RISE` + `PRIMITIVE_CLICK` | Rise (0.3, 40ms) → Click (0.9) | Heavy vault lock bolt disengaging. |
| **Auth Failure / Tamper** | `PRIMITIVE_THUD` | 3× Thuds (Scale 1.0, 50ms gap) | Harsh mechanical rejection; deadbolt locked. |
| **Grid Column Detent** | `PRIMITIVE_TICK` | 1× Tick (Scale 0.40) | Subtle tactile click when pinch locks into new column. |
| **Cryptographic Shred** | `PRIMITIVE_QUICK_RISE` + `PRIMITIVE_THUD` | Ramp (0.2→1.0) → Thud (1.0) | High-energy physical destruction confirmation. |

---

## 9. Jetpack Compose Production Theme & Architecture

The following sections document the exact Kotlin token definitions and composables ready for integration into the `com.obscura.gallery` codebase.
