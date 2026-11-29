# Unreleased

- **Breaking (Android):** native callers now get screen results through `InlayNavigator.registerForResult<R>(activity or fragment) { ... }` and the returned `InlayResultLauncher` (`push`, `presentDialog`, `createFragment`, `createDialogFragment`). The `onResult` overloads of `push`, `presentDialog`, `createFragment` and `createDialogFragment` are removed: their callbacks captured the caller, so after a rotation the result went to a destroyed Activity.
- Android: a Flutter fragment or dialog open during a config change (rotation, dark mode, resize) no longer reports `null` right away; it is restored and its result reaches the recreated caller.
- Android: fixed a Flutter dialog disappearing after a config change.

# 0.2.1

- Android: fixed the TalkBack focus border not showing on Flutter screens embedded with `createFragment` and on Flutter dialogs.

# 0.2.0

- Android: fixed a crash when a Flutter screen is restored after the app process is killed.
- Android: fragments and dialogs now keep their full route data across process death.
- iOS: the engine is now destroyed as soon as its screen goes away.
- iOS: fixed `flutter build swift-package` failing on newer SwiftPM versions.

# 0.1.1

- iOS plugin now supports Swift Package Manager alongside CocoaPods
- Relaxed `meta` constraint to `^1.16.0` for wider Flutter SDK compatibility

# 0.1.0

- Initial release
- Type-safe navigation between native and Flutter screens in both directions, with typed screen results delivered as already-decoded values (`FlutterRouteWithResult` / `FlutterDialogRouteWithResult`)
- Multi-engine management on top of `FlutterEngineGroup` with automatic engine lifecycle, optional prewarming, and a configurable Dart entrypoint
- Cross-engine key-value storage synchronized in real time between Flutter isolates and native code, with typed store wrappers and optional `InlayCubit` BLoC integration
- Cross-engine theme and locale propagation (`InlayAppearance`)
- Dialog and bottom-sheet routes in transparent native containers, integrating with go_router, auto_route, and imperative routing
- SwiftUI embeddings (`InlayFlutterView`, `.inlayDialog`) and Android Fragment hosting; Jetpack Compose support via the separate `inlay_compose` package
- Automatic schema-drift detection via a generated schema fingerprint
- In-memory fakes for widget testing (`package:inlay/testing.dart`)
