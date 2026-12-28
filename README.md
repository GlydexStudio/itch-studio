# itch studio

An app for managing Glydex Studio on itch.io. This build is Phase 4.

## What Phase 4 adds

- **Build manager.** Add a file, a zip, or a folder from your phone. It is copied into the app and kept until you remove it. Builds are listed by project and platform, with their version label and size.
- **Upload to itch.io with Butler.** Open a build, choose a project, channel, and version, and upload. Before the upload starts, the app shows Butler's report on the channel's current build, and you confirm that the upload replaces it.
- **Progress and history.** The upload shows progress when Butler reports it, and each attempt is recorded with its result. An upload counts as succeeded only when Butler exits without errors.
- **Check Butler.** The Build manager menu runs Butler's version command. This shows whether Android runs Butler on your phone.

Phases 1 to 3 are still here: Workspace notes, Account sign-in, Projects and their sync, the API key, devlog drafts, the theme editor page, and Settings backup.

## How uploads work

- The upload uses your saved API key through Butler's `BUTLER_API_KEY` setting. The key is never put on the command line.
- The default channel name is the platform (`windows`, `linux`, `osx`, `android`, `html5`). Butler uses channel names to tag platforms, so keep the defaults unless you have a reason to change them.
- Keep the app open while an upload runs. Android can stop an upload if the app is closed. The next time you open the Build manager, that upload is marked "interrupted".
- Stopping an upload can leave the channel partly updated. Check the channel on itch.io afterwards.

## Limits you should know about

- Butler is included only in builds made by the CI workflow, which downloads itch.io's linux-arm64 Butler. The APK is arm64 only.
- The Android side of Butler has not been run yet. "Check Butler" will show whether it works on your phone.
- Builds take up space in the app's storage. Nothing is deleted automatically; remove builds you no longer need.
- Upload history is kept when a build is removed.
- The app does not sign Windows or macOS builds, and does not create previews of what will change on itch.io.

## Build it without a PC

1. Unzip `itch-studio-phase4.zip`. Copy the files over your `itch-studio` folder, replacing the old ones.
2. In Termux, from inside the `itch-studio` folder:

   ```
   git add -A
   git commit -m "Phase 4"
   git push
   ```

3. Open the Actions tab, open the newest "Build APK" run, and download the `itch-studio-debug` artifact.
4. Unzip it and install `itch-studio.apk`.

The workflow log's "Fetch Butler" step says whether Butler was included. If it failed, the APK still builds and the Build manager says Butler is missing.

The APK is signed with a debug key. Store releases need a release keystore, which comes later.

## Status

Not compiled yet. Phase 4 builds on Phases 1 to 3. If a build fails, paste the last 40 lines of the failed step's log.
