# Handy Printer - Guidelines for AI Agents & Developers

## AGENT WORKFLOW & CODE MAP (.agent_manifest.json)

### MANDATORY CODE MAP CONSULTATION
Before attempting any code modification, agents **MUST** consult `.agent_manifest.json` to identify the architectural pattern, data flow and the specific files responsible for the feature. Do not guess file paths.

### MANIFEST MUST BE UPDATED WITH EVERY CHANGE
Any change to the app **MUST** include a matching update to `.agent_manifest.json` in the same change (same edit session and same commit). This applies whenever you:
* Add, rename, move, or delete a source file, asset, or native (C++/JNI) file.
* Add, remove, or change a feature, preference, or UI screen.
* Change data flow, interfaces between layers, or DI/object-graph construction.
* Change build configuration (Gradle, version catalog, CMake, SDK levels, dependencies) or the app version.
* Fix or introduce an item listed under `known_gaps_and_stubs`.

When updating, also bump `manifest_meta.last_updated` (and `manifest_meta.app_version` on releases). Keep paths repo-relative and accurate. A change is not complete until the manifest reflects it. If a change truly has no effect on the map (e.g., a pure logic fix inside an existing function), still bump `last_updated` and update any description that changed.

### GIT COMMIT ATTRIBUTION
Do **NOT** add AI attribution to commits or PRs: no `Co-Authored-By: Claude ...` (or any AI co-author) trailers and no "Generated with Claude Code" lines. Commits are authored by the repository owner only.

## PROJECT CONVENTIONS

* **Distribution:** F-Droid. No Google Play Services, Firebase, ML Kit, proprietary or telemetry libraries, and no prebuilt binaries checked into the repo. Dependencies must be GPLv3-compatible and come from Maven Central / Google Maven. Ask the owner before adding any binary data file.
* **LAN only:** The app must never contact the printer vendor's cloud or any other internet service. All traffic goes to printers the user added: MQTT/TLS 8883, FTPS (implicit TLS) 990, camera RTSPS 322 or TLS JPEG 6000, SSDP discovery on UDP 2021/1990. The TLS certificate is pinned on first successful login (`net/PrinterTls.kt`); never replace that with a trust-all manager.
* **App name:** The display name is "Handy Printer" (with a space): launcher label (`app_name`), UI text, fastlane `title.txt`, README, release titles. Identifiers that can't contain spaces stay `HandyPrinter`: GitHub repo, `rootProject.name`, APK file names (`HandyPrinter-X.Y.Z.apk`), `APP_NAME` in `scripts/build-release.sh`, class/theme names.
* **Branding:** Original UI, icon and wording. Don't copy the vendor app's artwork, icons, screenshots or text; vendor/product names only to describe compatibility.
* **Architecture:** Compose UI (`ui/**`) -> AndroidViewModel (StateFlow) -> `printer/ConnectionManager` (ref-counted `PrinterConnection` per printer) -> hand-written protocol clients in `net/` (MQTT 3.1.1, FTPS, SSDP, camera). Report JSON is deep-merged and parsed in `printer/ReportParser.kt` into `PrinterState`; commands are built in `printer/PrinterCommands.kt`.
* **Dependency wiring:** Manual. `HandyPrinterApp` creates one `AppContainer` (store, connection manager, app scope); reach it with `context.appContainer`.
* **Preferences:** `data/PrinterStore.kt` (shared prefs `printers`, excluded from backup because it holds access codes). To add a setting: add a field to `AppSettings`, read it in `loadSettings()`, write it in `updateSettings()`, and add a `SettingSwitch` in `ui/settings/SettingsScreen.kt`.
* **Strings:** all UI text goes in string resources, never inline: `strings_common.xml` (shared action labels like Cancel / Save / Retry), `strings_domain.xml` (enum labels: `GcodeState` / `SpeedLevel` / `CameraMode.labelRes`, print stages), `strings_printer.xml`, `strings_files.xml` (Files + Send), `strings_app.xml` (nav, settings, setup, notifications); `strings.xml` keeps app name and channel names. Use `stringResource` in composables (hoist out of non-composable lambdas), `getApplication<Application>().getString` in ViewModels, `getString` in the service. Positional format args (`%1$s`), plurals for counts.
* **Reproducible builds:** keep the `ArtProfile` task disabling and `dependenciesInfo` block in `app/build.gradle.kts`, keep the release build type without a `signingConfig`, and never add path-, time- or machine-dependent build inputs (see Release workflow).

## RELEASE WORKFLOW

When the owner asks for a new release / release build ("do a release", "cut 1.0.1", "new release build"), the agent runs **all** of these steps itself. That request is the approval to commit, tag, push `master` + the tag to GitHub, build, and publish the GitHub release. It is **not** approval to push to the fdroiddata fork (step 8 asks first).

The app ships on F-Droid with **reproducible builds**: F-Droid builds the tag from source and publishes it with the owner's signature only if its unsigned APK is byte-identical to the signed APK on the GitHub release (`Binaries:`/`binary:` URL + `AllowedAPKSigningKeys` in the recipe). Every release therefore needs the signed APKs from `scripts/build-release.sh` on GitHub.

1. **Version**: never add to an already released `CHANGELOG.md` section; every new change set is a new version. Bump the patch version unless told otherwise.
   Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`.
2. **Changelogs**: add `## [X.Y.Z] - YYYY-MM-DD` to `CHANGELOG.md` (Added / Improved / Fixed), and `fastlane/metadata/android/en-US/changelogs/<code>.txt` (short `•` bullets, plain text, under 500 characters). `<code>` is the recipe's `CurrentVersionCode`, i.e. the `versionCode`.
   Also replace the `whats_new_items` string-array in `strings_app.xml` with the new release's highlights (the same points as the fastlane changelog): the app shows them once after the update.
3. **README.md**: update features if user-visible behavior changed.
4. **Manifest**: update `.agent_manifest.json` (`manifest_meta.app_version`, `last_updated`, and any affected entries).
5. **Commit and tag**: one commit `Release X.Y.Z: <summary>` (no AI attribution), then an annotated tag `git tag -a vX.Y.Z -m "Handy Printer X.Y.Z"`. Push `master` and the tag (`git push origin master vX.Y.Z`). If the tag has been pushed, never move or re-create it: fix forward with a new version.
6. **Build the signed APKs**: `scripts/build-release.sh vX.Y.Z` (several minutes, run it in the background). It reads the keystore and passwords from `~/.config/handyprinter-release/release.env`. **Never read, print, cat or grep that file, and never ask for the password in chat.** If the file is missing, stop and ask the owner to create it (format at the top of the script). The script ends by printing the certificate SHA-256: it must equal `89aad7c7de8ac9d1b641ecb1e74e6676523c48060f63f20acab8481830101e08` (`AllowedAPKSigningKeys`). If it differs, stop and tell the owner.
   Output: `dist/vX.Y.Z/HandyPrinter-X.Y.Z.apk`.
   Never build release APKs from the working tree or Android Studio: only a fresh clean build of the tag reproduces, and the script's signing flags (v2+v3 only, `--alignment-preserved`) are required for F-Droid's signature copy.
7. **GitHub release**: `gh release create vX.Y.Z dist/vX.Y.Z/*.apk --title "Handy Printer X.Y.Z" --notes "<the CHANGELOG section>"`. If `gh` is missing or not authenticated, tell the owner to create the release for the tag in the browser and upload the APKs. The asset names must stay exactly as built: the recipe downloads `https://github.com/fearmikey/HandyPrinter/releases/download/v%v/HandyPrinter-%v.apk`.
8. **F-Droid**: the inclusion MR is <https://gitlab.com/fdroid/fdroiddata/-/merge_requests/64901> (opened 2026-12-29; check its state first). After it is merged there is nothing to do here (once merged, F-Droid's checkupdates picks up the new tag and verifies against the GitHub APKs). While the MR is open, update `metadata/com.fearmikey.handyprinter.yml` on the `com.fearmikey.handyprinter` branch (worktree `~/fdroid/fdroiddata-handyprinter`): every build entry's `versionName`/`versionCode`/`commit` (full hash of the release commit) and `CurrentVersion`/`CurrentVersionCode`. Ask before pushing to the fork, and only push after the GitHub release has its APKs (the MR pipeline downloads them).
