# Nornir（诺伦）Engineering & Design Principles

Nornir is an iOS 26+ native SwiftUI app uniting three daily rituals along a shared calendar timeline:
1. **账单 (Spend)** — Zero/minimal manual bookkeeping via Apple Pay / SMS / Back-Tap Screenshot App Intents + local OCR/AI + merchant memory.
2. **饮食 (Meals)** — Snap-a-photo meal calorie & macro estimation via user-configured OpenAI-compatible Vision AI (DeepSeek / Doubao / Custom) + barcode & quick portion adjustment.
3. **训练 (Train)** — Ultra-simple calendar-centric gym workout log (equipment, weight, reps) with CloudKit Public DB catalog sync + local custom machines + optional Apple Calendar sync.

## Mandatory Skills

Before editing UI or interactions, read:
- `.agent/skills/ios26-liquid-glass/SKILL.md`
- `.agent/skills/swiftui-fluid-interaction/SKILL.md`

## Core Architecture & App Store Rules

1. **SwiftData + CloudKit Safety (Strict)**:
   - Every `@Model` property MUST have a default value or be `Optional`.
   - NEVER use `@Attribute(.unique)` (unsupported by CloudKit).
   - Every relationship MUST be `Optional` with explicit inverse.
   - Store compressed meal photos with `@Attribute(.externalStorage)`.
   - Container setup must gracefully fall back to local SwiftData when iCloud entitlement/account is unavailable (Simulator / personal signing).
2. **App Store BYOK Compliance**:
   - Core features (Train + Calendar, Manual/Barcode Meals, Local OCR + Rule/FoundationModels Bookkeeping) MUST work with **zero API key** (Guideline 2.1).
   - First AI upload MUST show an explicit user consent prompt naming the user-configured third-party provider (Guideline 5.1.1 / 5.1.2).
   - NEVER add external purchase links for third-party API keys inside the app (Guideline 3.1.1).
3. **Zero-Server / Zero-Cost**:
   - Personal data stays on-device + user's private iCloud (`CloudKit Private DB`).
   - Developer-managed gym equipment catalog syncs via `CloudKit Public DB` (with bundled `GymEquipmentSeed.json` offline fallback and soft-delete `isArchived`).
   - API keys are stored exclusively in iOS Keychain (`KeychainStore`), never in UserDefaults or SwiftData.
4. **Verification**:
   - Regenerate project after adding/removing files via `xcodegen generate`.
   - Verify with `xcodebuild build` and `xcodebuild test` against iOS Simulator.
5. **Dual-Platform Release & Update Runbook (Mandatory Confirmation Gates)**:
   - For ANY app version update, APK/iOS release build, website update/deploy, CloudKit schema deploy, or TestFlight/App Store/Google Play submission, ALWAYS follow `docs/RELEASE-UPDATE-GUIDE.md`.
   - ALWAYS pause at each confirmation gate (version/scope, build/asset review, CloudKit Production, website deploy, store submission, Git commit/push) and obtain explicit user confirmation before executing irreversible or external-facing actions.
   - NEVER archive/upload iOS App Store builds using a Beta Xcode toolchain; explicitly use the public GM Xcode (`DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer`).
