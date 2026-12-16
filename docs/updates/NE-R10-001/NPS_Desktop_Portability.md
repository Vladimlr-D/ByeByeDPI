# Native desktop portability — NPS architecture assessment

Status: assessment only, no Windows/Linux/macOS executable or accepted native platform. Scope follows the owner-approved B+ document: Android phone/tablet/windowed runtime first, native Windows separately. A desktop Android runtime is not a host VPN.

Source review at f94ffcb3cead46c1b90858e1afc549b496ec2112:
- ResearchRunner.kt uses coroutine primitives and can be evaluated for a platform-neutral core; ResearchProbeClient.kt already uses JVM sockets/streams and coroutine primitives, but route, cancellation, deadline and socket contracts must be audited before reuse. No claim that all network logic is portable.
- ResearchStore.kt uses Android Context and AtomicFile; replace platform storage with crash-safe atomic file implementation and migrate explicit versioned DTOs. AppearanceProfile/WorkspacePresentation/AppearanceColors and transfer codec are largely pure Kotlin/Gson; extract without duplicating semantics. AppearancePreferences uses SharedPreferences; NativeAppearance, R2Ui and WindowRefreshController are Android adapters.
- NativeEngine.kt uses Android Service/Messenger/Process/Os, NativeWorkerPool.kt binds eight Android worker services, TestService.kt uses foreground service/notifications/network subscriptions/SystemClock/AtomicFile. These are platform-bound; do not copy Android service code into desktop runtime.
- The desktop port must retain exact worker isolation, lifecycle/cleanup proof, network budget, direct vs controlled route receipts, evidence validity, no fake PASS, no automatic strategy application and stable monotonic clock. The current Android execution-deadline defect must not be hidden by a desktop implementation.

Proposed platform interfaces (future implementation, not existing API):
1. MonotonicClock + scheduler/deadline cancellation; PlatformWorkerController (admit/launch, health, isolated endpoint, close, confirmed process termination); PlatformRouteController (authorized network route setup, proof, release).
2. DurableStore and SettingsStore; desktop implementation with atomic replace, versioned data-only migration, locks and restricted access. No cross-platform assumption about Android app package selection or routing exclusions.
3. PlatformNetworkIdentity and TransportAdapter, explicit unsupported capabilities. Windows tunnel/process implementation requires native OS integration and reviewed privilege boundaries; never assume emulator/desktop process routes host traffic. Design Windows first; Linux/macOS later.
4. Presentation adapter for desktop-native windowing, keyboard/mouse/focus, resizable panes, same profile schema and fallback geometry. Use platform refresh preferences where supported; never claim actual display mode from preference or force global settings.

Acceptance: identical pure core fixtures across platforms, independent transport/route proof, 1–8 worker safety and actual fixed8 laboratory policy as applicable, cancellation/stop/resume/crash recovery, no cross-run memory contamination, visual and keyboard accessibility matrix, signed native binary with documented install/uninstall and platform restrictions. Windows native is NOT_IMPLEMENTED. This assessment does not block the integrated Android APK after Android UI source and host gates are satisfied.
