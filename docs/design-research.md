# DonatikovAI UI Design & JavaFX 21 Technical Research

> **Scope:** Primary-source audit of DonatikovAI's current UI (`origin/main` + local uncommitted diff), ergonomic reference patterns from ChatGPT Desktop and Kimi Code, and verified JavaFX 21.0.6 CSS/scene-graph capabilities and constraints.
> **Target Stack:** Java 21, OpenJFX `21.0.6` (`org.openjfx:javafx-controls:21.0.6` in `pom.xml`).

---

## A. Current UI & Slop Audit (`origin/main` + Local Working Tree)

Inspected directly from `git show origin/main:...` for `styles.css` (864 lines), `ChatView.java` (1,365 lines), `SettingsDialog.java` (721 lines), `MainApp.java` (700 lines), and `git diff` against the local working tree.

### 1. Fake "Liquid Glass" Without Backdrop Blur
- **Where:** `styles.css` header comment (`Apple Liquid Glass (macOS Tahoe / iOS 26) Design System`), `.toolbar`, `.sidebar`, `.input-bar`, `.assistant-bubble`, `.settings-card`, and `SettingsDialog.java:416-431` (`applyLiquidGlassElevation`).
- **Problem:** JavaFX 21 has **no `backdrop-filter` / real-time behind-node Gaussian blur**. The stylesheet fakes glass by stacking semi-transparent `linear-gradient(...)` fills (`rgba(255,255,255,0.62..0.86)` in light, `rgba(26..44, 33..53, 48..74, 0.52..0.72)` in dark) with gradient specular borders (`rgba(255,255,255,0.95..0.98)` / `rgba(120,180,255,0.22)`) and chained `InnerShadow` + `DropShadow` in Java (`SettingsDialog.java:417-430`). Without real optical refraction, semi-transparent panels over a blue-purple gradient look muddy, hazy, and low-contrast.

### 2. Blue-Purple Gradient Backdrops & Glowing Blue Chrome
- **Where:** `styles.css:48, 86, 94, 99, 377, 383` (`.root`, `.app-root`, `.settings-root`).
- **Exact values:**
  - Light: `linear-gradient(from 0% 0% to 100% 100%, #DCE6F7 0%, #EEF2FA 48%, #E5E0F6 100%)` (ice-blue to lavender-purple).
  - Dark: `linear-gradient(from 0% 0% to 100% 100%, #090D16 0%, #101726 48%, #161329 100%)` (navy-slate to deep violet).
- **Problem:** Classic AI-UI "blue-purple slop" backdrop. Every primary action (`.primary-button`, `.send-button`, `.new-chat-button`, `.toggle-button:selected`, `.user-bubble`, `.settings-badge-icon`) also uses a glossy 3-stop blue gradient (`#42A0FF -> #0A84FF -> #0066DB`) with a colored blue `dropshadow` glow (`rgba(10, 132, 255, 0.32..0.45)`), creating visual noise and fighting the conversation content for attention.

### 3. Capsule / Pill Overuse (`999px` Everywhere)
- **Where:** `styles.css:469, 492, 530, 542, 557, 607, 634, 643, 662, 712, 767, 775, 813, 853`.
- **Problem:** Nearly every control—standard `.button`, `.secondary-button`, `.danger-button`, `.text-field`, `.password-field`, `.combo-box`, `.toggle-button`, `.status-pill`, `.temp-mode-pill`, `.preset-pill`, `.char-counter-label`—is forced into `-fx-background-radius: 999px`. Pill-shaped single-line text fields (`apiKeyField`, `searchField`) and full-width sidebar buttons (`+ New Chat`, `Rename`, `Delete`) clip visual alignment, waste horizontal padding, and clash with squircle containers (`18px` `TextArea`, `22px` cards/bubbles, `14px` list cells).

### 4. Decorative Glyphs, Raw Text Buttons & Marketing Copy in Chrome
- **Where:**
  - `SettingsDialog.java:199-204`: Sparkle glyph `Label("✦")` inside a glowing 38×38 blue `.settings-badge-icon`, paired with self-referential marketing subtitle `"Liquid Glass Control Center · OpenRouter BYOK & Inference"`.
  - `SettingsDialog.java:695`: Theme toggle reads `"Dark Glass"` / `"Light Glass"` instead of plain `"Dark"` / `"Light"`.
  - `ChatView.java:228-320`: Top bar packs 9 controls (`DonatikovAI`, `Model:`, 260px `ComboBox`, `Free only (:free)` checkbox, `Mode: Mock (Offline)` / `Mode: Live (OpenRouter)` toggle, spacer, `Export`, `Stats`, `Settings`) with zero iconography—all text-only pill buttons.
  - `ChatView.java:1240`: Pipe-delimited verbose status bar (`Mode: Live (OpenRouter)  |  Ready  |  DB: MySQL connected`) duplicates the mode already shown in the top bar.

### 5. Heavy & Inconsistent Shadows
- **Where:**
  - `styles.css`: `.toolbar` (`radius: 18, y: 4`), `.sidebar .list-cell:selected` (`radius: 10, y: 2`), `.user-bubble` (`radius: 18, y: 5` blue glow), `.assistant-bubble` (`radius: 16, y: 4`), `.button` (`radius: 8, y: 2`), `.primary-button` (`radius: 14, y: 3` blue glow), `.text-field:focused` / `.combo-box:focused` (`radius: 12` blue halo), `.combo-box-popup` (`radius: 24, y: 8`).
  - `SettingsDialog.java:416-431`: Hardcoded Java `DropShadow(radius=22, y=8)` + `InnerShadow(radius=6, y=1.2)` on every `.settings-card` (while `MainApp.java:401-402` reuses `.settings-card` in Stats dialog *without* calling `applyLiquidGlassElevation`, creating inconsistent card elevation across dialogs).

### 6. Broken Typography & Spacing Inconsistencies
- **Broken CSS font stacks (critical JavaFX 21 bug):**
  - `styles.css:12`: `-fx-font-family: "-apple-system", "SF Pro Display", "SF Pro Text", "Inter", "Segoe UI", sans-serif;`
  - `styles.css:332, 340`: `-fx-font-family: "JetBrains Mono", "SF Mono", "Cascadia Code", "Consolas", monospace;`
  - Per the official OpenJFX 21 CSS Reference Guide (Section C), **JavaFX CSS does not support comma-separated font-family lists**; these silently fail and fall back to the JVM default font.
- **Inconsistent spacing & radii:**
  - `ChatView.java:332` sets `new VBox(10)` on sidebar while `styles.css:143` sets `-fx-spacing: 12px` and `-fx-padding: 16px 13px` (non-4px grid).
  - `ChatView.java:451` sets `new VBox(12)` on `messagesContainer` while `styles.css:230` sets `-fx-spacing: 15px` and `-fx-padding: 24px 30px`.
  - `ChatView.java:503-506` hardcodes `sendButton` to `96×54` with `20px` radius next to an `18px`-radius `TextArea` (`maxHeight: 110`).
  - `ChatView.java:230, 435-445` injects hardcoded inline styles (`#422006`, `#a16207`, `#fde68a` on `.db-fallback-banner`, `-fx-font-size: 16px` on `brandLabel`), bypassing CSS theme tokens.
- **Chat message architecture (`origin/main`):** Both user and assistant messages are rendered as iMessage-style `maxWidth: 640` bubbles with asymmetric corner radii (`22px 22px 6px 22px` vs `22px 22px 22px 6px`) and heavy drop shadows (`ChatView.java:949-956`).

### 7. Note on Local Uncommitted Changes (`git diff`)
Two files have uncommitted local changes on top of `origin/main` (which is also 6 commits ahead of local `main`):
1. `src/main/java/uz/inha/donatikovai/model/AppConfig.java`: Changes `DEFAULT_SYSTEM_PROMPT` from `"You are DonatikovAI, a helpful and concise assistant."` to `""`.
2. `src/main/java/uz/inha/donatikovai/ui/ChatView.java` (+357/-24 lines): Replaces `activeStreamingBodyLabel` (`Label`) with a pure-JavaFX Markdown renderer (`VBox` + `TextFlow` + `Text`) supporting fenced code blocks, headings (`#..####`), blockquotes, ordered/unordered lists, horizontal rules, bold/italic/inline-code/links during both static rendering and live streaming.
   - **Carry-forward issues in the local diff:** Inline `setStyle(...)` with hardcoded hex colors (`#38383a`, `#d1d1d6`, `#3b82f6`, `#11161f`, `#f1f5f9`, `#f5f5f7`, `#1c1c1e`, `#93c5fd`), comma-separated monospace font strings (`'JetBrains Mono', 'Fira Code', 'Monospaced', monospace` — broken in JavaFX 21), and full `target.getChildren().clear()` re-render on every single SSE token. Assistant responses are still wrapped inside `.assistant-bubble` (`maxWidth: 640`).

---

## B. Reference Architecture (ChatGPT Desktop + Kimi Code)

Derived from official primary sources:
- **OpenAI ChatGPT Desktop & Apps SDK UI:** [OpenAI Apps SDK UI Guidelines](https://developers.openai.com/apps-sdk/) and [`@openai/apps-sdk-ui`](https://github.com/openai/apps-sdk-ui) design system.
- **Moonshot AI / Kimi Code:** [Kimi Code Docs](https://www.kimi.com/code/docs), [code.kimi.com](https://code.kimi.com), and [`MoonshotAI/kimi-code`](https://github.com/MoonshotAI/kimi-code) (including its official dark/light theme token definitions).

### 1. Layout Shell Proportions & Quiet Chrome
- **Master-detail split with 1px structural hairlines:** Both ChatGPT Desktop and Kimi Code use a collapsible left navigation sidebar paired with a centered main conversation column, separated by a single `1px` low-contrast hairline rather than drop shadows or floating cards.
- **Sidebar width & density:**
  - Standard desktop sidebar width: **260px** (collapsible to maximize reading/writing width).
  - Row density: compact single-line or tight two-line rows (`32–40px` height, `6–8px` border radius, subtle neutral hover/active fill—no borders, no drop shadows on selected rows).
  - Top of sidebar: quiet `New chat` action (full-width subtle surface or icon+label button, not a glowing neon CTA). Secondary actions (`Rename`, `Delete`) belong in hover/context menus or subtle icon buttons rather than permanent full-width colored pills at the bottom.
- **Header / model picker placement:**
  - ChatGPT Desktop keeps the top header minimal (`48–52px` tall, flat background matching the canvas, no shadow): sidebar toggle + **Model Picker** on the left (clean dropdown trigger with model name and chevron), utility actions (`Export`, `Stats`, `Settings`) as quiet icon/ghost buttons on the right.
  - Mode/filter controls (`Free only`, `Mock/Live`) should be compact, low-contrast controls inside the model picker popover or a quiet secondary chip—not competing primary pills in the header.

### 2. Message Layout: User Bubble vs. Borderless Assistant Prose
- **Centered reading column:** Constrain the conversation stream to a comfortable measure (`max-width: 720–760px`, centered in the viewport) so lines stay ~65–80 characters wide on wide monitors.
- **User messages:** Right-aligned compact rounded container (`16–18px` radius, `max-width: ~70–75%` of column, flat neutral elevated surface fill with zero drop shadow) anchoring the prompt.
- **Assistant messages:** **Borderless prose directly on the canvas** (no card, no bubble border, no drop shadow). Maximizes reading comfort for long-form Markdown, headings, lists, and code blocks, matching both ChatGPT Desktop and Kimi Code. Subtle metadata (model name / timestamp / token count) sits quietly above or below in muted secondary text.

### 3. Composer Bar
- **Unified grounded surface:** Centered at the bottom of the reading column (`max-width: 720–760px`), styled as a single rounded container (`16–20px` radius) with a 1px hairline border and subtle focus ring—containing the auto-expanding `TextArea` on top/left and a compact circular/squircle icon send button (`32–36px`) nested inside the bottom-right corner of the composer box.
- **Quiet status strip:** Minimal 11px muted hint/status line centered beneath the composer (avoiding redundant pipe-delimited banners).

### 4. Code Block Styling
- Distinct flat surface step (darker than canvas in dark mode, light neutral `#F6F6F7` / `#F4F4F5` in light mode) with a `1px` neutral border and `8–10px` radius.
- Compact header bar (`28–32px`) showing the lowercase language label on the left in muted monospace and a quiet `Copy` button on the right.
- Monospace font restricted strictly to inline code, fenced code blocks, model IDs, and numeric metrics (per Kimi Code's typography rules).

### 5. Neutral Color Ramps & Restrained Accents
Both OpenAI's Apps SDK UI and Kimi Code reject blue-tinted slate/purple backdrops in favor of **near-monochrome, neutral charcoal/off-white ramps**:
- **Dark mode (neutral graphite/charcoal, zero blue/purple cast):**
  - Canvas: `#171717` / `#1C1C1E` (or Kimi Code charcoal `#141416`)
  - Sidebar: `#111112` / `#141415` (one step darker than canvas)
  - Elevated surfaces (user bubble, composer, cards, popups): `#242426` / `#262628`
  - Code block surface: `#111113` (recessed)
  - Hairline borders: `rgba(255, 255, 255, 0.08)` (default), `rgba(255, 255, 255, 0.14)` (hover/active)
  - Text ramp (aligned with Kimi Code tokens): primary `#F5F5F5` (`textStrong`), secondary `#A1A1AA`, muted `#737373` / `#888888` (`textDim`).
- **Light mode (clean warm/neutral white):**
  - Canvas: `#FFFFFF`
  - Sidebar: `#F7F7F8`
  - Elevated surfaces (user bubble, composer): `#F4F4F5` / `#FFFFFF` with `1px` `#E5E5E5` hairline
  - Text ramp: primary `#1A1A1A` (`textStrong`), secondary `#52525B`, muted `#71717A` (`textDim`).
- **Accent & semantic discipline (from Kimi Code + OpenAI Apps SDK):**
  - Reserve primary accent (`#4FA8FF` dark / `#1565C0` light in Kimi Code, or neutral monochrome inverted button in ChatGPT) strictly for focus rings, active links, primary CTA, and selection states.
  - Semantic colors only for real state feedback: success `#4EC87E` / `#16A34A`, warning `#E8A838` / `#D97706`, danger `#E85454` / `#DC2626`.

### 6. Typography & Tabular Numbers
- **Weights:** Regular (`400`) for prose, Medium (`500`) for sidebar items and labels, Semi-Bold (`600`) for headings and active controls—avoid `800` extra-bold except on brand wordmarks if any.
- **Scale & rhythm:** `14px` body prose (`line-spacing` ~4px), `13px` UI chrome, `11–12px` metadata/captions, `12.5–13px` monospace code. Strict `4px`/`8px` spacing grid.
- **Tabular numbers:** Token counts, timestamps (`HH:mm`), temperature values (`0.70`), and analytics metrics must align cleanly without jitter during streaming or slider drags.

---

## C. JavaFX 21.0.6 Technical Constraints & Capabilities

Verified directly against the official **OpenJFX 21 CSS Reference Guide** ([`cssref.html`](https://openjfx.io/javadoc/21/javafx.graphics/javafx/scene/doc-files/cssref.html)) and **JavaFX 21 Javadocs** ([`openjfx.io/javadoc/21/`](https://openjfx.io/javadoc/21/)).

### 1. What Works Natively in JavaFX 21

| Capability | Primary-Source Mechanism | Design Application for DonatikovAI |
| :--- | :--- | :--- |
| **CSS Looked-up Colors (Theme Tokens)** | Define custom color variables on `.root` and override on `.root.dark-theme` (e.g., `-app-bg: #171717;`). Looked-up colors resolve lazily at apply time and react dynamically when style classes toggle (`cssref.html`, *Looked-up Colors*). Also supports `derive(<color>, <pct>)` and `ladder(...)`. | Single source of truth for Light/Dark neutral ramps—eliminate all inline hex `setStyle(...)` calls in `ChatView.java`. |
| **Layered Backgrounds & Insets** | `Region` supports comma-separated layers for `-fx-background-color`, `-fx-background-insets`, and `-fx-background-radius`, plus `-fx-border-color`, `-fx-border-width`, `-fx-border-radius`, `-fx-border-insets` (`cssref.html`, *Region*). | Build crisp 1px hairlines, focus rings (e.g., outer ring inset `-2px`, inner border `0`, fill `1px`), and subtle recessed code surfaces with zero heavy shadows. |
| **Crisp Vector Icons (`SVGPath` / `-fx-shape`)** | Either `javafx.scene.shape.SVGPath` (inherits `Shape`/`Node` CSS, `-fx-fill`/`-fx-stroke`) or a `Region` with `-fx-shape: "M..."` + `-fx-scale-shape: true` + `-fx-background-color: -app-icon-color` (`cssref.html`, *Region* & *SVGPath*). | Replace decorative Unicode glyphs (`✦`) and noisy text-only toolbar buttons with clean 14–16px monochrome vector icons (Lucide/Heroicons SVG path data) that automatically recolor on `:hover` and theme switch. |
| **Bundled Custom Fonts (`Font.loadFont`)** | `Font.loadFont(InputStream, double)` / `Font.loadFonts(InputStream, double)` registers `.ttf`/`.otf` fonts from classpath resources (`src/main/resources/fonts/`) with the FX graphics system (`javafx.scene.text.Font` javadoc). | Bundle **Inter** (UI/prose) and **JetBrains Mono** (code + numeric metrics) as `.ttf` resources and load them once in `MainApp.start()` / `Launcher`, then reference a **single** exact family name in CSS (`-fx-font-family: "Inter";`). |
| **Rich Markdown & Code Blocks (`TextFlow` + `VBox`)** | `TextFlow` supports `-fx-line-spacing`, `-fx-tab-size`, `-fx-text-alignment`, and mixed `Text` / inline `Label` / `Region` children (`javafx.scene.text.TextFlow` javadoc & `cssref.html`). | Render borderless assistant prose in `VBox` + `TextFlow` using CSS style classes (`.md-h1`, `.md-code-block`, `.md-quote`, `.md-inline-code`) instead of inline hex strings. For streaming, append/update only the trailing block or throttle re-renders to avoid O(n²) node churn per token. |
| **Programmatic Transitions** | `FadeTransition`, `TranslateTransition`, `ScaleTransition`, `ParallelTransition`, and `Timeline` + `KeyValue`/`KeyFrame` (`javafx.animation` javadoc). | Use sparingly for dialog entrance (`150–180ms` subtle fade), copy-button feedback, or sidebar collapse—never on every hover state unless lightweight. |
| **`ScrollPane` Viewport Styling** | Target `.scroll-pane` and `.scroll-pane > .viewport { -fx-background-color: transparent; }` with `setFitToWidth(true)`, plus slim `.scroll-bar .thumb` styling (`cssref.html`, *ScrollPane*). | Keeps chat canvas and settings sheet seamless with zero default Modena gray border/background bleed. |
| **Container Spacing** | `HBox` and `VBox` support `-fx-spacing: <size>;`; `GridPane` supports `-fx-hgap` / `-fx-vgap` (`cssref.html`, *HBox*, *VBox*, *GridPane*). | Keep all spacing tokens in CSS (or aligned constants on a 4px grid) so Java constructors and CSS never contradict each other. |

### 2. What Does NOT Exist in JavaFX 21 CSS (Do Not Use)

Verified directly against the **Limitations** and property tables of the OpenJFX 21 CSS Reference Guide (`cssref.html`):

1. **No `backdrop-filter`:** True frosted/refractive glass blur behind translucent panels is unsupported in JavaFX CSS. Attempting to fake it with translucent gradients produces muddy chrome; use solid opaque neutral surfaces + 1px hairlines instead.
2. **No CSS `transition` / `@keyframes`:** Smooth hover/focus transitions cannot be declared in CSS. Either accept crisp instant state changes (standard for native desktop apps) or animate explicitly via `javafx.animation`.
3. **No comma-separated `-fx-font-family` fallback stacks:** Explicitly documented under *Limitations*: *"JavaFX CSS does not support comma-separated font family names in the `-fx-font-family` property"*. Always pass **one** family name (ideally a bundled TTF loaded via `Font.loadFont`) or a single generic family (`"System"`, `"Monospaced"`).
4. **No `font-variant` / `font-variant-numeric: tabular-nums`:** Explicitly documented under *Limitations*: *"There is no equivalent for the `font-variant` property."* To achieve jitter-free tabular numbers in token counters, timestamps, and temperature readouts, style numeric labels with the bundled monospace font (`JetBrains Mono`) or a font whose default figures are tabular.
5. **No CSS `gap` / `box-shadow` / `rem` / CSS Custom Properties (`--var`):** Use `-fx-spacing` (HBox/VBox) or `-fx-hgap`/`-fx-vgap` (GridPane), `-fx-effect: dropshadow(...)` (sparingly), `px`/`em` units, and JavaFX looked-up colors (`-app-*`).
6. **No `line-height` shorthand on fonts:** Explicitly documented under *Limitations*. Control line rhythm on `Label` and `TextFlow` via `-fx-line-spacing: <number>` (extra vertical space in pixels between lines).

---

## Primary Sources Cited

1. **Repository Source Files (`origin/main` & working tree):** `pom.xml`, `src/main/resources/css/styles.css`, `src/main/java/uz/inha/donatikovai/ui/ChatView.java`, `src/main/java/uz/inha/donatikovai/ui/SettingsDialog.java`, `src/main/java/uz/inha/donatikovai/MainApp.java`, `src/main/java/uz/inha/donatikovai/model/AppConfig.java`.
2. **OpenJFX 21 CSS Reference Guide:** https://openjfx.io/javadoc/21/javafx.graphics/javafx/scene/doc-files/cssref.html (*Looked-up Colors*, *Region*, *TextFlow*, *SVGPath*, *VBox/HBox*, *Font Limitations*).
3. **OpenJFX 21 API Javadocs:**
   - `javafx.scene.text.Font`: https://openjfx.io/javadoc/21/javafx.graphics/javafx/scene/text/Font.html
   - `javafx.scene.text.TextFlow`: https://openjfx.io/javadoc/21/javafx.graphics/javafx/scene/text/TextFlow.html
   - `javafx.animation.FadeTransition`: https://openjfx.io/javadoc/21/javafx.graphics/javafx/animation/FadeTransition.html
4. **OpenAI ChatGPT Desktop & Apps SDK UI:**
   - OpenAI Apps SDK UI Guidelines: https://developers.openai.com/apps-sdk/
   - `@openai/apps-sdk-ui` Design System: https://github.com/openai/apps-sdk-ui
   - ChatGPT Desktop App: https://openai.com/chatgpt/desktop/
5. **Moonshot AI / Kimi Code:**
   - Kimi Code Official Docs & Custom Themes: https://www.kimi.com/code/docs and https://code.kimi.com
   - Kimi Code GitHub Repository: https://github.com/MoonshotAI/kimi-code
