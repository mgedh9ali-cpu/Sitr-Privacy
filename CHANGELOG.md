# 1.5.1 (7)

- Four primary actions: screen protection, notification privacy guidance, Quick Settings tile setup and Settings.
- One black full-display dimmer at a single strength across portrait and landscape, plus an opt-in opaque full cover with a mandatory stop control that hides while Sitr is open. Sitr screens use Android screenshot protection. Turn on/off with the same action from the app, tile, widget or launcher shortcut.
- Removed active usage polling, ambient sensors, notification listener, accessibility service and usage/boot permissions; notification previews are configured in Android itself.
- Existing installs retain the application ID, language, theme, strength and biometric lock; old background automation and active sessions are disabled on migration.
- Physical viewing-angle privacy is not possible with a software overlay. No camera or Internet permission in the core APK. Real-device verification remains separate.

# 1.4.0 (5)

- Ship one core APK with a single launcher task and one privacy tile. The shield starts dimming on return from the permission grant. Advanced tools are grouped separately.
- Coalesce visual changes per frame and resize the overlay on configuration changes.

- Clear-center edge rendering, cached paint inputs, optional ambient bands and 800 ms fade.
- Opt-in window signals with no window-content capability, no fallback polling, and explicit screen-off gating.
- Multi-window schedules, opt-in weekly durations, protected launcher actions, widget profiles and Koin core.
- Added rendering pixel assertions, dashboard screenshot smoke test, scheduling and service tests. Grant overlay access only on an isolated test device for the service test.

# 1.3.0 (4)

- Added opt-in stronger dimming per orientation, dark, edge and narrow reading presets, and larger Arabic dashboard controls. Emergency mode uses the strongest bounded setting.
- Limited repeated usage queries during adjustments and disabled ambient sensing while waiting or applying an app rule.
- Added HyperOS troubleshooting and the Android background restriction indicator. Physical Redmi, One UI and battery endurance testing remain unverified.

# 1.2.0 (3)

- Integrated reviewed changes from audit-and-improvements. Retained the current toolchain, offline permission boundaries and authenticated launcher commands.
- Added a strength ring, summaries, adaptive icons, accessible widgets, timer controls and confirmed settings imports.
- Fixed overnight schedule recovery and stale timer updates. Reduced timer wakeups and edge drawing. Moved shortcut refresh and face analysis off the main thread.
- Added permission checks for all APKs and regression tests for scheduling, settings imports and reading mode.
# 1.1.0 (2)

Arabic and English selector, RTL layout independent of system locale, compact strength controls, grouped navigation, reusable drawing resources and Android 16 usage checks.

# 1.0.0 (1)

Initial Android release. Overlay, edge gradient and reading curtain, profiles, app rules, scheduler, emergency controls, five quick tiles, three widgets, diagnostics, local backups and an optional offline face-count edition.
