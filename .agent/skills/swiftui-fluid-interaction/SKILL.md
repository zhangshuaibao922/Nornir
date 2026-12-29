---
name: swiftui-fluid-interaction
description: Apple fluid motion, spring physics, interruptible gestures, and multimodal haptic feedback guidelines for SwiftUI on iOS 26+. Read before writing animations, custom gestures, sheets, or feedback logic in Nornir.
---

# SwiftUI Fluid Interaction & Motion Rules (Nornir)

Translated directly from Apple's *Designing Fluid Interfaces* and *Principles of Great Design* for native SwiftUI on iOS 26+.

## 1. Zero Latency — Respond Immediately

- Interactive pills, floating buttons, and set-logging controls must respond **on press** (use native `.glassEffect(.regular.interactive())`, `.buttonStyle(.glass)`, or immediate visual state updates).
- Never block the user on a full-screen loading spinner when logging a meal photo or payment screenshot: immediately insert a lightweight pending state / optimistic row and update smoothly when AI completes.

## 2. Springs Over Fixed-Duration Curves

All stateful UI transitions in Nornir use SwiftUI springs (inherently interruptible and velocity-preserving):

| Use Case | SwiftUI Animation Token (`NornirMotion`) | Why |
| :--- | :--- | :--- |
| Standard state change (calendar month/week fold, expand/collapse, sheet transition) | `.spring(response: 0.35, dampingFraction: 1.0)` | Critically damped, calm, zero distracting wobble. |
| Snappy control feedback (filter chip, glass morph, tab pill) | `.spring(response: 0.28, dampingFraction: 0.92)` | Fast, crisp, tactile. |
| Momentum / celebratory moment (PR unlocked, quick-set logged, swipe release) | `.spring(response: 0.38, dampingFraction: 0.80)` | Subtle physical bounce earned by motion/achievement. |

- **Never lock out user interaction** while an animation is running.
- Respect `@Environment(\.accessibilityReduceMotion)`: when true, fall back to `.easeInOut(duration: 0.18)` opacity cross-fade without spatial travel or bounce.

## 3. Symmetric Spatial Consistency

- Anything that appears from an anchor (e.g., floating Liquid Glass quick-action menu expanding via `GlassEffectContainer` + `glassEffectID`) must collapse back into that same anchor.
- Use native `.navigationTransition(.zoom(sourceID:in:))` where appropriate for photo-to-detail inspection so content emerges directly from its thumbnail.

## 4. Multimodal Feedback (Causality, Harmony, Utility)

Use SwiftUI's `.sensoryFeedback(...)` modifier synchronized with state transitions:

- **`.impact(flexibility: .soft)`**: Incrementing weight/reps (`+2.5kg`), selecting a calendar date, toggling a filter chip.
- **`.success`**: Completing a logged workout set, finishing an AI meal analysis, auto-logging an expense.
- **`.warning` / `.error`**: Duplicate transaction detected, missing API key, network failure.
- **Restraint**: Never fire haptics on passive scrolling or every keystroke.

## 5. Pre-Ship UI Craft Checklist

Before considering any screen done, verify:
1. Numeric values use `.monospacedDigit()`.
2. Liquid Glass is strictly on floating chrome / toolbar controls — zero glass on list rows.
3. Works gracefully in Light Mode, Dark Mode, and Dynamic Type (`Accessibility 1` doesn't clip).
4. Empty states feel warm, calm, and actionable (never blank white space or developer jargon).
5. Destructive actions either support immediate Undo or use native `.confirmationDialog`.
