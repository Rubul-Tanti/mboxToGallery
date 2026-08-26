# Mbox File Mover

A native Android app (Kotlin + Jetpack Compose + Material 3) that helps you
move files out of another app's `Android/data/com.community.mbox.in/files/Download/d`
folder using only legitimate, documented Android APIs — the Storage Access
Framework (SAF). It does **not** use root, exploits, hidden APIs, or any
filesystem bypass.

## Honest limitation, up front

Starting with Android 11, Android itself restricts what can be selected in
the SAF folder picker — on stock Android, most subdirectories under
`Android/data` (including another app's private folders) cannot be picked at
all; the picker's "Use this folder" button is disabled for them. Whether
`Android/data/com.community.mbox.in/files/Download/d` is selectable on your
device depends on your Android version and OEM. This app requests access the
correct way and clearly reports if Android refuses — it never pretends to
have access it doesn't.

If your device does allow the folder to be picked (some OEM file managers,
some older/rooted-but-unmodified test devices, or future OS behavior
changes may differ), the app will work exactly as described below.

---

## Project structure

```
MboxFileMover/
├── build.gradle.kts                 (root)
├── settings.gradle.kts
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
└── app/
    ├── build.gradle.kts
    ├── proguard-rules.pro
    └── src/main/
        ├── AndroidManifest.xml
        ├── res/...
        └── java/com/example/mboxfilemover/
            ├── MainActivity.kt
            ├── MainViewModel.kt
            ├── model/
            │   ├── FileItem.kt
            │   └── MboxUiState.kt
            ├── data/
            │   ├── SafManager.kt
            │   ├── PreferencesManager.kt
            │   ├── FileRepository.kt
            │   └── FileMoveManager.kt
            ├── worker/
            │   └── MoveFilesWorker.kt
            └── ui/
                ├── MboxScreen.kt
                ├── FileRow.kt
                └── theme/ (Color.kt, Type.kt, Theme.kt)
```

Package name: `com.example.mboxfilemover` (intentionally **not**
`com.community.mbox.in`, which belongs to the other app).

---

## 1. Opening the project in Android Studio

1. Install Android Studio (Ladybug or newer recommended).
2. `File > Open...` and select the `MboxFileMover/` folder.
3. Android Studio will detect the Gradle project and automatically generate
   the missing `gradlew` / `gradlew.bat` scripts and `gradle-wrapper.jar`
   (this project ships `gradle-wrapper.properties` pointing at Gradle 8.7;
   Android Studio fetches the wrapper jar for you on first sync).
4. Let Gradle sync finish. If prompted, install the requested Android SDK
   Platform (API 35) and Build-Tools via the SDK Manager.

## 2. Building the APK

**From Android Studio:** `Build > Build Bundle(s) / APK(s) > Build APK(s)`.
The debug APK will appear at `app/build/outputs/apk/debug/app-debug.apk`.

**From the command line** (after Android Studio has generated the wrapper):

```bash
./gradlew assembleDebug
```

## 3. Installing the APK on a physical Android phone

1. On the phone: enable Developer Options (Settings > About phone > tap
   "Build number" 7 times), then enable **USB debugging**.
2. Connect the phone via USB and accept the RSA debugging prompt.
3. From Android Studio, click **Run ▶** with the phone selected as the
   target device — or via command line:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## 4. Testing the SAF permission flow

1. Launch the app. On first run you should see the "Connect the Mbox
   folder" screen (no repeated auto-prompting).
2. Tap **Grant Access**. The system folder picker opens.
3. Navigate toward `Android/data/com.community.mbox.in/files/Download/d`.
   - If Android lets you select it: confirm, and the app should show the
     file list.
   - If Android disables selection for that folder (expected on many
     stock-Android 11+ devices): you cannot proceed past the picker for that
     specific folder — this is Android's own restriction, not an app bug.
4. Force-stop the app (Settings > Apps > Mbox File Mover > Force stop) and
   relaunch it. It should **not** re-prompt — it should silently reuse the
   persisted permission and show the file list directly (task requirement
   #33/#4).

## 5. Testing file listing

1. With access granted, confirm every file/folder in the target directory
   appears with correct name, size (e.g. "4.2 MB"), and an icon matching its
   type (video/image/PDF/archive/audio/document/generic).
2. Add or remove a file in that folder from another app, then tap the
   refresh icon in the top bar — the list should update.

## 6. Testing a small file move

1. Select one small file (checkbox).
2. Confirm "1 files selected" updates and **Move Selected** is enabled.
3. Tap **Move Selected**, pick a destination (e.g. `Download`) in the
   system picker.
4. Confirm the "Move `<filename>`?" dialog, then confirm the move.
5. Watch the progress overlay reach 100%, then confirm the "1 files moved
   successfully" dialog appears.
6. Verify the file now exists at the destination and is gone from the
   source list after it auto-refreshes.

## 7. Testing a large file move

1. Select a large file (several hundred MB or more) alongside 1–2 smaller
   files, then move them.
2. Confirm the progress overlay shows byte-level progress
   (`450 MB / 1.0 GB`) and percentage, and that it updates smoothly rather
   than jumping straight to 100%.
3. Put the app in the background during the move (press Home). Because the
   move runs in a `WorkManager` `CoroutineWorker` promoted to a foreground
   service with a progress notification, it should continue running; when
   you return to the app, the progress overlay should reflect the current
   state.
4. Confirm the destination file's size matches the source exactly once
   complete.

## 8. Testing failed copies

Ways to simulate a copy failure safely:

- **Fill the destination volume** (or pick a destination with very little
  free space) and attempt to move a file larger than the free space. Expect:
  *"There isn't enough storage space to complete the move."* and confirm the
  original file **still exists** in the source folder afterward.
- **Revoke destination access mid-move**: start a large move, then quickly
  revoke the destination folder's permission via Settings if your device
  exposes that. Expect a copy failure message and the source file intact.
- **Cancel mid-move**: tap **Cancel** on the progress overlay during a large
  copy. Expect the app to return cleanly to the file list (no crash) and the
  source file to remain intact (any partial destination file is cleaned up
  automatically).

In every failure case, confirm the app never deletes the source until the
destination copy is verified — this is enforced in `FileMoveManager.moveFile()`.

## 9. Testing denied permissions

1. From a fresh install, tap **Grant Access** and then back out of / cancel
   the system picker without selecting a folder.
2. Confirm the app shows a message like *"Access was not granted. You can
   try again anytime."* and returns to the "Connect the Mbox folder" screen
   — it must not crash and must not silently retry the prompt in a loop.
3. Similarly, deny the POST_NOTIFICATIONS runtime permission prompt (Android
   13+) and confirm file moves still work — notifications are best-effort
   only.

## 10. Testing Android-version differences

Using Android Studio's Device Manager (or physical devices), test on at
least:

- **Android 10** (API 29) — the app's `minSdk`. SAF is available; the
  Android/data restriction behaves somewhat differently than 11+.
- **Android 11 / 12** (API 30/31) — the `Android/data` picker restriction is
  fully in effect; confirm the app's "Access not available" messaging (task
  requirement #34) is shown rather than any workaround being attempted.
- **Android 13** (API 33) — confirm the POST_NOTIFICATIONS prompt appears
  once and behaves as expected.
- **Android 14 / 15+** (API 34/35) — confirm the foreground-service-typed
  WorkManager notification (`FOREGROUND_SERVICE_TYPE_DATA_SYNC`) is required
  and works correctly for large moves.

Record and compare, for each version, whether the target Mbox subdirectory
is selectable at all in the system picker — this is expected to vary and is
outside this app's control.
