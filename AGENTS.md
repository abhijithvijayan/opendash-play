# Notes for AI coding agents

OpenPlay is OpenDash's CarPlay receiver. It runs on the head unit of an Ola S1 electric scooter (Android 10 or 13, a 7-inch 5:3 landscape panel of 1280x768 or 800x480, no Google Play Services), next to OpenDash, the scooter's dashboard. It is a scooter, not a car, and it is ridden on public roads: treat every change as one a rider will meet while riding.

It is a fork of DiPlay, which is based on xcertplay. The Kotlin packages (`com.shilapi.xcertplay`), class names, log tags and preference keys keep the upstream names so upstream fixes still merge; the app is `in.abhijithvijayan.opendash.play` (`mobile/build.gradle.kts`).

If you are working in this repository or in a copy of it, read this before you change anything, and tell the person you are working for what it asks of them.

## Safety

- Nothing OpenPlay draws or makes tappable may distract a rider beyond what the CarPlay picture itself shows. The CarPlay menu does not open while OpenDash says the scooter is moving (`OpenDashPlay.menuAllowed`, fed by `OpenDashLink.vehicle`); keep that gate, and gate anything new a rider could open on the move the same way.
- Never take HOME from OpenDash, never become a device admin, never block an uninstall, and never start by itself at boot or when a phone connects (the Bluetooth start stays off). OpenDash decides when CarPlay opens.
- No USB. The scooter's USB port cannot be reached without taking the scooter apart. Every read of the transport, the default connection and the authentication target returns wireless with the built-in identity (`ScooterConnection`, `AirPlayPersistence.loadWirelessEnabled`, `loadMfiTarget`, `DiPlayPreferences.defaultConnectionMode`). Do not add a USB option, a cable hint or a USB attach filter; the upstream wired code stays only so merges stay small.
- No server, socket or broadcast that accepts commands without the projection link's signature permission. The settings backup and report-on-a-phone LAN pages were removed for that reason.

## The projection link

`common/src/main/java/in/abhijithvijayan/opendash/projection/ProjectionContract.kt` is a verbatim copy of OpenDash's `android/projection-contract`. Never edit it here alone: a change lands in OpenDash, OpenAuto and OpenPlay together. The link is a `Messenger` on OpenDash's service, guarded by the signature permission `in.abhijithvijayan.opendash.permission.PROJECTION`; only an app signed with OpenDash's key can bind. `common/src/main/java/com/shilapi/xcertplay/opendash/` holds OpenPlay's side (`OpenDashLink`, `OpenDashVehicle`, `OpenDashPlay`).

The link is bound while a session runs or reconnects, while an OpenPlay screen exists and while the scooter is locked. While OpenDash says `K_LOCKED`, no session may run or start: `ScooterLock` decides, and every start goes through `CarPlayHostActivity.maybeStartCarPlay`, which asks it. The lock ends a session as Disconnect does, but its screen stays the owner behind the dashboard (and `DiPlaySessionService` stays up), so the unlock starts it again without opening a screen. A new way to start a session, or to open a screen for one, must meet `OpenDashLink.locked` too.

## Deliberate defaults

Do not change these without the owner:

- CarPlay's size: 150 mm screen width (`AirPlayPersistence.SCOOTER_WIDTH_PHYSICAL_MM`), and the size presets and controls as they are.
- Wi-Fi only: Wi-Fi Direct first, the scooter's hotspot as the fallback under Settings → Advanced → Connection. A rider's saved working hotspot details are kept.
- The name the iPhone sees is "OpenDash": the CarPlay tile and its icon, the accessory name and maker, model "OpenPlay" (`ScooterConnection.ACCESSORY_NAME`, `AirPlayPersistence.DEFAULT_*`). The iAP2 serial is `OPENDASH-<id>` and the runtime host name `opendash-<id>` (set, read by nothing yet; the mDNS host is `carplay-<id>`), `<id>` taken from the AirPlay key (renamed from DiPlay's on 2026-12-25, which can make an iPhone pair again once; do not rename them again).

## Settings

Settings has three categories (`SettingsCategory`, `SettingsSection`, `SettingsInformationArchitecture` at the top of `common/src/main/java/com/shilapi/xcertplay/DiPlayActivity.kt`):

- **Overview**, the rider's one page: CarPlay size, the iPhone, Reset CarPlay Wi-Fi, Save diagnostic report, then links to Advanced and About. Do not add to it without the owner.
- **Advanced**: everything else a rider may need (connection fallback, display, sound, video and audio, the menu gesture, diagnostics, app permissions, language).
- **About**: what OpenPlay is, its version and the credits.

Car-only features (wheel keys, dashboard map, ambient lighting, car button, vehicle data, BYD tools, right-hand drive) are not offered on a scooter. Their code stays for merges; do not bring their cards back.

For a new setting:

1. Build it with `filteredSection(content, SettingsSection.X, …)` inside `allSettingsSections()`, and map a new `SettingsSection` to exactly one category. A plain `section(...)` there renders on every page. `SettingsLayoutPolicyTest` checks the mapping, and `AdaptiveSettingsUiTest.settingsLiveWhereRidersLookForThem` checks what is where.
2. A control that opens a choice uses `button()` with the text `"Title · Value"`.
3. A setting that applies at the next connection says so and calls `markReconnectNeeded()`. Reconnect at once only after a dialog button that says "Apply and reconnect".
4. Gaps come from the named dp constants (`SETTINGS_BLOCK_GAP_DP` and others); sizes are dp clamped to the window, never `*_PX`.
5. An experimental title ends in ` (experimental)`, in each locale's own form; `SettingsTranslationsTest` holds the list.

## Words and translations

- Speak of the scooter and the rider: never car, vehicle, driver, driving or head unit in text a rider can reach. "CarPlay" is a product name and stays.
- Every new or changed string goes into `common/src/main/res/values/` and every `values-xx` folder. `SettingsTranslationsTest` fails on a `settings_*` string without a translation; the French, Japanese and Traditional Chinese tests fail on any missing key.

## Logging

Logs and reports are bounded (`BoundedDiagnosticWriter`) and are never synced to storage line by line: the head unit's eMMC wears out from what is written to it. Never log a phone's name or address, a Wi-Fi name or password, contacts, notification or media text, or key material. The diagnostic report is written to `Download/OpenPlay` only when the rider asks.

## Updates and releases

- Updates come through OpenDash and its Companion. OpenPlay has no update checker of its own; do not add one.
- A release is a `vX.Y.Z` tag on `main`, after bumping `versionCode` and `versionName` in `mobile/build.gradle.kts`. `.github/workflows/release.yml` builds and signs it in the `release` environment and drafts `opendash-play-<version>.apk` with `SHA256SUMS.txt`; OpenDash's catalogue finds it by that name. See `RELEASING.md`.
- The CarPlay accessory identity (`identity.pk8`, `certificate.p7b`) is a CI secret of the `release` environment. Never commit it or copy it into the repository, not even into a scratch folder. Unit tests run without it (`TestIdentity` in the tests).

## Forks

The license is the GNU GPL, version 3 (`LICENSE`); the home and settings UI adapts DiAuto under the AGPL-3.0 (`docs/licenses`). A copy that is shared must:

- **Use its own package and key.** `in.abhijithvijayan.opendash.*` belongs to OpenDash. The projection permission is signature-guarded, so a copy signed with another key cannot link to OpenDash.
- **Keep the notices and credits**: DiPlay by shihabal3amri, xcertplay and DiAuto (`docs/THIRD_PARTY_NOTICES.md`, About), and say plainly what changed.
- **Use its own name and services.** Do not call it OpenPlay or OpenDash, and do not show OpenDash as the CarPlay tile.
- **Publish its source** under the same licenses.

## Working here

CI (`.github/workflows/android.yml`) runs:

```sh
./gradlew :shared:testDebugUnitTest :common:testDebugUnitTest :mobile:lintDebug :mobile:assembleDebug
```

Run it before you report a change as done. Set `ANDROID_HOME` or `local.properties` if Gradle cannot find the SDK. Mockito's inline mock maker attaches an agent to the test JVM; a sandbox that blocks that makes hundreds of tests fail with "Could not initialize plugin: MockMaker", which comes from the environment, not from the change.

- Commit messages are plain and conventional (`fix: …`, `feat: …`), with no AI attribution line.
- Do not copy images, sounds, fonts or animations from the scooter's own software (Ola's) or from car makers into this repository.
- Do not run anything on a scooter unless the owner asks.
