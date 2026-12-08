# News Prompter ChatGPT

A portrait filming studio for a solo news presenter. Read an Arabic or English script next to the lens, record video with sound, and send the finished take to your assistant through your own Google Drive. The local studio works on first launch, including in airplane mode.

| Build identity | Value |
| --- | --- |
| Android package | `com.andrewmetry.newsprompterchatgpt` |
| Minimum Android | 8.0 / API 26 |
| Compile and target SDK | 36 |
| Drive token filename | `fcm-token-chatgpt.txt` |
| Release variant | Signed Android App Bundle for Play internal testing |

## First local build

1. Extract the archive. Open the directory containing `settings.gradle.kts` in Android Studio. The Gradle wrapper and its JAR are included. Use JDK 17.
2. Install Android SDK Platform 36, SDK Platform-Tools and Android SDK Build-Tools 36.0.0 through SDK Manager. Set `ANDROID_HOME` or let Android Studio create `local.properties`.
3. Build with `./gradlew :app:assembleDebug` (Windows: `gradlew.bat :app:assembleDebug`). Install with `./gradlew :app:installDebug` on a USB-connected phone with debugging enabled.
4. For an offline build, leave the supplied example untouched. For a connected build, follow the account setup below and place the downloaded configuration at `app/google-services.json`, then rebuild. This is the only local configuration file required for FCM and Google sign-in. The Firebase and Google Cloud console settings and signing credentials are account-side prerequisites.

## Google and Firebase setup, in order

1. **Choose your signing identities.** Determine which build you will install. For debug, run `./gradlew :app:signingReport` after your first debug build. For a directly installed signed build, run `keytool -list -v -keystore upload.jks -alias upload`. Record the certificate SHA-1 values. For a Google Play installation, get the **app signing key certificate SHA-1** from Play Console → your app → App integrity → App signing. Play signs the APK installed on your phone with that certificate. You can add this fingerprint after Play generates the key on the first upload.
2. **Create a Firebase project.** In Firebase Console, create or select a project. Analytics is optional and unused by this app. In Project settings → General → Your apps, add an Android app with package **com.andrewmetry.newsprompterchatgpt**. Add the applicable SHA-1 fingerprints.
3. **Enable APIs in the same Google Cloud project.** Select the project linked to Firebase, open APIs & Services → Library, and enable **Google Drive API** and **Firebase Cloud Messaging API (HTTP v1)**. Firebase Authentication, Firestore and Firebase Storage are unnecessary.
4. **Configure consent.** In Google Auth Platform → Branding, enter the app name, support email and developer contact. In Audience, choose External for a personal Gmail account, leave it in Testing for private development, and add the presenter's Google account as a test user. Under Data Access, add `https://www.googleapis.com/auth/drive` (full Drive access). It is a restricted scope. Google can require verification for broader distribution. Play internal-testing access and OAuth test-user access are managed separately.
5. **Check Android OAuth clients.** Under Google Auth Platform → Clients (or APIs & Services → Credentials), ensure there is an **Android** OAuth client for each package/SHA-1 pair used in step 1. Create missing clients with the exact package above. Reuse an existing matching client in this project. The app requests Google account email and Drive authorization through Google Play services. No web client ID, service-account key, Firebase Auth provider, or source edit is required in the Android client.
6. **Download the real configuration.** In Firebase → Project settings → General → your Android app, download `google-services.json` and place it in `app/`. In GitHub, put its entire raw JSON text in the Actions secret `GOOGLE_SERVICES_JSON`. Keep the repository's `app/google-services.json.example` as a guide. The real file is ignored by Git.
7. **Connect the phone.** Install the configured build on a phone with Google Play services. In the intro, choose **Sign in with Google**, select the test account and grant the requested Drive access. Allow camera and microphone for filming. On Android 13+, allow assignment notifications. These actions are also available from the studio after onboarding. The app keeps the queue tied to the first connected Drive account.

Once connected and online, the app creates the following structure in **My Drive**. If an assistant has a separate account, share the News Prompter folder with that account with sufficient access to create assignment files and retrieve recordings. Access to Drive and permission to send FCM messages are separate.

```text
News Prompter/
  fcm-token-chatgpt.txt
  Assignments/
    market-open.json
    DONE_previous-story.json
  Recordings/
    market-open__20261208-093012.mp4
    free__20261208-094207.mp4
```

## Send an assignment

Save a UTF-8 JSON document in the Assignments folder. Use a unique, stable ID for each story and a timestamp with a time zone. The JSON filename can differ from the ID. The same ID must appear in the push.

```json
{
  "id": "market-open",
  "headline": "صباح الأسواق",
  "script": "أهلاً بيكم في نشرة النهارده.\n\nأول خبر معانا من واشنطن.",
  "created_at": "2026-12-08T09:30:00-05:00"
}
```

Send an **FCM HTTP v1 data message** from the assistant's trusted environment. Read the current device token from the root token file. For the example below, save the JSON as `message.json` and substitute that token. Omit the optional script for long stories. The FCM payload limit is 4096 bytes, including the other fields. With a headline-only push, tapping the alert opens that assignment immediately and shows a waiting state until its Drive script arrives.

```json
{
  "message": {
    "token": "DEVICE_TOKEN_FROM_DRIVE",
    "android": { "priority": "high" },
    "data": {
      "assignment_id": "market-open",
      "headline": "صباح الأسواق",
      "script": "أهلاً بيكم في نشرة النهارده.\n\nأول خبر معانا من واشنطن."
    }
  }
}
```

For a manual sender test, authenticate the Google Cloud CLI as a principal with the Firebase Cloud Messaging API Admin role (or permission `cloudmessaging.messages.create`) on the project. Send from the trusted machine:

```bash
gcloud auth login
PROJECT_ID='your-firebase-project-id'
curl --fail-with-body -X POST \
  -H "Authorization: Bearer $(gcloud auth print-access-token)" \
  -H "Content-Type: application/json" \
  --data-binary @message.json \
  "https://fcm.googleapis.com/v1/projects/${PROJECT_ID}/messages:send"
```

Use the data-only format above so Android invokes the app's assignment routing. A notification-composer broadcast uses a different delivery path. The high-importance **Filming assignments** channel requests heads-up display. Android, Do Not Disturb and the phone's notification settings control actual presentation. Tapping a new headline during an active take opens it after that take stops.

## Film a story

- Use the title dropdown for **Scripts** and **Assignments**. Use **Studio → Scripts** to create, edit or delete local scripts. Each nonempty line starts a paragraph. Assignment files are sorted newest first by `created_at`.
- **Play** scrolls the script with the display frame clock. In **Controls**, set speed from 5 to 220 density-independent pixels per second (initially 38) and type size from 26 to 80 sp (initially 44). Each + or − tap changes the respective value by exactly one. Drag the script manually or tap a paragraph to align it with the gold line.
- The line is at 38% of the available filming screen. Previous, Next and Restart jump to the guide. Text direction and alignment follow each paragraph. Mirroring flips each paragraph horizontally.
- Choose **Camera: Above script** or **Camera: Below script**. The 9:16 pane uses a shared CameraX preview/recording source and portrait crop. Front camera is the default. Recording uses FHD where supported with HD/lower fallback. The script, guide and app controls stay outside the recorded video.
- **START VIDEO RECORDING** and **Play** are independent. Start scrolling before or after starting your take. **STOP VIDEO RECORDING** finalizes it. Keep the filming activity visible while recording. Leaving it stops and finalizes the current take.
- **Hide bar** leaves a way to restore the controls and retains the stop action during recording. Fullscreen hides system bars. The keep-awake preference starts off. Playback and recording each keep the screen awake automatically.
- **Studio → My recordings** shows the title, local date, duration and upload state. Tap **Play video** to open the app-owned MP4 with a compatible installed player.

## Synchronization and recovery

SQLite stores scripts, cached assignments, take metadata, Drive file IDs and resumable session URLs. MP4 files live in the app's private files directory. The app asks for no shared storage permission. Uninstalling or clearing app storage removes local-only material. Uploaded copies remain in Drive.

WorkManager waits for a connection and retries with exponential backoff. Uploads use 4 MiB chunks, persist the session, and query Drive for its acknowledged offset after interruption. Each take gets a preallocated Drive ID. If Drive received the last chunk before the app closed, the worker reconciles the existing file before trying again. Expired sessions restart with the same file ID. Local MP4s remain available after upload.

Assignment completion is a separate durable step. A successfully uploaded take is marked Uploaded even if the assignment rename has to retry. An assignment received by push before its JSON file exists stays pending until the matching file appears. Completed files receive exactly one `DONE_` prefix. Local free takes use `free` as the filename prefix. Times in filenames use the device's local time.

Inbox sync runs when the app opens, on push, through **Sync assignments**, and via periodic background work. Android schedules background work according to connectivity, battery and process state. During setup and token rotation, the device updates `fcm-token-chatgpt.txt` with its current token. This filename represents one filming device per Drive account. A second installation connected to the same folder can replace that token.

## GitHub Actions → signed AAB → internal testing

1. Extract this ZIP into the repository root, including the hidden `.github/` directory, Gradle wrapper files and `.gitignore`. Push the **contents** of the extracted project.
2. Use your existing upload key for an existing Play app. For a new app, generate a key once on your own computer and keep an independent backup:

   ```bash
   keytool -genkeypair -v -storetype JKS -keystore upload.jks \
     -alias upload -keyalg RSA -keysize 2048 -validity 10000
   base64 -w0 upload.jks > upload-key.base64
   ```

   On macOS, use `base64 < upload.jks | tr -d '\n' > upload-key.base64`. In PowerShell, use `[Convert]::ToBase64String([IO.File]::ReadAllBytes("upload.jks"))`. Store these files outside the checkout.

3. In repository Settings → Secrets and variables → Actions, set the following repository secrets:

   | Secret | Contents |
   | --- | --- |
   | `KEYSTORE_BASE64` | Base64 of the binary upload keystore |
   | `KEY_ALIAS` | Private key alias, for example `upload` |
   | `KEYSTORE_PASSWORD` | Keystore password |
   | `KEY_PASSWORD` | Private key password |
   | `GOOGLE_SERVICES_JSON` | Complete downloaded Firebase client JSON, as raw text |

4. Run **Build signed Android bundle** from Actions, or push to `main`. The workflow installs `platform-tools`, `platforms;android-36` and `build-tools;36.0.0`, runs `:app:bundleRelease`, verifies the signature and publishes the AAB as a workflow artifact. The version code is the GitHub workflow run number. Start a new run for a new Play version code. Re-running a previous run preserves its original number.
5. Download the workflow artifact, extract `app-release.aab`, and upload it under Play Console → Testing → Internal testing. Configure Play App Signing, add testers, publish the internal release and install using the opt-in link. Register the **Play app signing** SHA-1 in the same OAuth project before testing sign-in with this installation.

For a locally signed release, export `KEYSTORE_FILE` (absolute path), `KEY_ALIAS`, `KEYSTORE_PASSWORD` and `KEY_PASSWORD`, place the real client JSON, then run `./gradlew :app:bundleRelease`. The result is under `app/build/outputs/bundle/release/`. Local builds default to version code 1 unless `GITHUB_RUN_NUMBER` is supplied.

## Verification

Run `./gradlew :app:testDebugUnitTest :app:lintDebug` for the Android JVM regression tests and static checks. The tests reopen a local database after an interrupted upload, replay a notification after assignment completion, and verify that control values persist. The release workflow runs the regression tests before publishing its artifact.

## Internal-test acceptance run

1. In airplane mode, create an Arabic script with an English paragraph. Check alignment, tap-to-jump, mirror and Restart. Verify speed 38 → 39 → 38 and font 44 → 45 → 44. Change the layout, close the app and check that the settings persist.
2. Start a selfie video and play the script. Position an object at the edge of the preview. Stop and play the take. Check sound, orientation, left/right mirroring, edge framing and the saved script title. Repeat with the rear lens and the other layout.
3. Queue a take offline. Reconnect and close the app during upload, then reopen it. Check the local take, a single complete MP4 in Drive, and the final Uploaded label.
4. Upload an assignment JSON, then send its data push with the app in the background. Tap the headline, film it, and verify the assignment-prefixed MP4 and the `DONE_` rename. Repeat without a script in the push, then with a script while Drive sync is delayed.
5. Deny camera/mic once, then try the record button again. Verify the permanent-denial path leads to system settings. Check alert permission, notification channel and screen-awake behavior on the actual filming phone.

**Troubleshooting.** Sign-in failure commonly comes from a package/SHA-1 mismatch, missing test user, wrong Cloud project, or missing Drive consent. Use **Studio → Drive settings → Reconnect Google account** to renew consent. If uploads wait, check the signed-in account, Drive storage, background-data settings and connectivity. If an assignment stays pending, confirm its JSON ID exactly matches the push and that the file is in the connected account's Assignments folder.

**Official references**

- [Android client signing certificates](https://developers.google.com/android/guides/client-auth)
- [Google Drive scopes](https://developers.google.com/workspace/drive/api/guides/api-specific-auth)
- [Drive resumable uploads](https://developers.google.com/workspace/drive/api/guides/manage-uploads)
- [Receive FCM messages on Android](https://firebase.google.com/docs/cloud-messaging/android/receive-messages)
- [FCM HTTP v1 authorization](https://firebase.google.com/docs/cloud-messaging/auth-server)
- [CameraX video capture](https://developer.android.com/media/camera/camerax/video-capture)
