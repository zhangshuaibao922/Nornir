---
name: ios26-liquid-glass
description: Apple iOS 26 Liquid Glass and Human Interface Guidelines design system rules for the Nornir iOS app. Read before creating or modifying any SwiftUI view, navigation structure, material surface, typography, or color token.
---

# iOS 26 Liquid Glass & Apple Design Rules (Nornir)

This skill enforces Apple's iOS 26 Liquid Glass visual language and Human Interface Guidelines across every screen of **Nornir（诺伦）**.

## 1. The Golden Layering Rule (Liquid Glass vs. Content)

Liquid Glass is a **floating navigation and control layer** that refracts content scrolling underneath it.

- **DO use Liquid Glass for:**
  - System navigation chrome (standard `TabView`, `NavigationStack` toolbars, sheets, popovers — let iOS 26 render these automatically; never hide or override system bar chrome with opaque backgrounds).
  - Floating action controls and quick-capture pills (`.glassEffect(.regular.interactive(), in: .capsule)`).
  - Grouped floating toolbars wrapped in `GlassEffectContainer(spacing:)` with `.glassEffectID(_:in:)` for smooth morphing transitions.
  - Native iOS 26 glass buttons: `.buttonStyle(.glass)` and `.buttonStyle(.glassProminent)`.
  - Compact floating controls overlaid on food photos/camera preview using `.glassEffect(.clear.interactive(), in: .capsule)`.
- **NEVER use Liquid Glass for:**
  - List rows, transaction records, meal cards, workout set rows, calendar cells, or text-heavy content panels.
  - Stacked glass-on-glass surfaces (legibility collapses).
  - Arbitrary decorative cards or neon/gradient glow gimmicks.
- **Content surfaces** must use clean semantic system backgrounds (`Color(.systemGroupedBackground)` for canvases, `Color(.secondarySystemGroupedBackground)` for grouped cards/rows).

## 2. Typography & Numeric Precision

- Always default to **SF Pro** (`Font.system(...)`) and Apple Dynamic Type text styles (`.largeTitle`, `.title2`, `.headline`, `.body`, `.subheadline`, `.caption`, `.footnote`) so user text size preferences scale naturally.
- Use `.fontDesign(.rounded)` sparingly for friendly hero metrics (daily calories, total volume) and **ALWAYS apply `.monospacedDigit()`** on every currency amount (`¥19.90`), calorie count (`540 kcal`), weight (`60 kg`), rep count, and calendar day number so values align cleanly without horizontal jitter.
- Build hierarchy through **weight + size + semantic color** (`.primary`, `.secondary`, `.tertiary`), not boxes and heavy dividers.

## 3. Color Discipline & Dark Mode

- Never hardcode raw white/black backgrounds or unadapted light-only hex values for text.
- Keep a restrained, Nordic-inspired semantic accent system defined in `NornirTheme`:
  - **Spend（账单）**: Deep Slate Indigo / System Indigo
  - **Meals（饮食）**: Warm Amber / System Orange (with Protein = Teal, Carbs = Blue, Fat = Orange)
  - **Train（训练）**: Nordic Emerald / System Mint-Green (with category tags using balanced system hues)
- Let color signal state and category, never decorate neutral chrome.

## 4. Layout, Restraint & Wayfinding

- Use an **8pt spacing grid** (`8 / 12 / 16 / 20 / 24 pt`) and generous breathing room (`16pt` standard horizontal margin, `20pt–24pt` section rhythm).
- Prefer Apple's **grouped inset list / rounded container** visual grammar with continuous corners (`.rect(cornerRadius: 20, style: .continuous)`).
- Every screen must answer **Wayfinding**: Where am I? (clear specific navigation title: `训练` / `饮食` / `账单`, never generic `首页`) What can I do right now? (one obvious primary action) How do I undo or dismiss?
- Follow **Simplicity, not minimalism**: keep primary actions effortless (1–2 taps), tuck advanced settings (AI Key, CloudKit sync details, CSV import) one level deeper inside Settings.

## 5. Accessibility & System Respect

- Never trap users behind blocking modals for non-destructive confirmations; prefer instant action + Undo toast/notification (Apple's **Agency** principle).
- Respect `@Environment(\.accessibilityReduceTransparency)` and `@Environment(\.colorSchemeContrast)`: rely on native `.glassEffect()` (which degrades automatically) and avoid low-contrast custom overlays.
- Every icon-only button MUST provide `.accessibilityLabel(...)`.
