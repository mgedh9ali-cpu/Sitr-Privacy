# Unreleased

- Fixed Kotlin JVM target (17) for JDK 21 compatibility and replaced ambiguous `lintRelease` with `lintCoreRelease lintFaceRelease` plus automated APK permission boundary checks in CI.
- Added adaptive and themed monochrome launcher icons, distinct `face` edition label, explicit backup/data-extraction exclusion rules, Android 13+ per-app `locales_config.xml`, and rounded accessible widgets.
- Hardened `State.kt`: strict JSON type validation, crash-safe startup load, tighter package name validation, Y2038-safe millisecond `untilMs` timer persistence, day-aware schedule transitions, and auto-resume support on boot.
- Hardened `Shade.kt` and `Filter.kt`: display cutout/system bar coverage, bounded rounded floating handle with drag-end persistence, resilient usage tracking, timer countdown in notification, reused drawing objects, and reduced edge overdraw.
- Hardened `Controls.kt`: fixed unreachable tile lock check, legacy shortcut stop compatibility, locale-aware dynamic shortcuts, unique PendingIntent request codes, and widget accessibility labels.
- Improved Compose UI and `face` mode: theme-aware system bar icons, preserved page state across resume, async strict UTF-8 import/export with lock-aware confirmation dialog, selected-apps filter with async icon loading, inbox app names, live timer card with +5m/clear, per-app language shortcut, live diagnostics, background CameraX executor with 480x640 target resolution, and expanded unit tests.

# 1.0.0 (1)

Initial Android release. Overlay, edge gradient and reading curtain, profiles, app rules, scheduler, emergency controls, five quick tiles, three widgets, diagnostics, local backups and an optional offline face-count edition.
