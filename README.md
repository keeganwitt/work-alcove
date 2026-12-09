# Work Alcove

<img src="docs/images/work-alcove-icon.png" alt="Work Alcove app icon" width="128" />

Work Alcove is an open-source Android work-profile manager. It uses Android’s managed profile to keep work apps, accounts, and files separate from the personal profile. It requires Android 9 or later and a device that supports managed profiles.

[Source code and issues](https://github.com/keeganwitt/work-alcove)

## Set up

Open Work Alcove and choose **Set up work profile**. The app opens the profile manager directly on subsequent launches. The **Main** and **Work Alcove** tabs list the apps in each profile.

If you already use a profile manager, open **Migrate a work profile** before removing the old profile. Record the apps you want to reinstall and export any files you need. Work Alcove verifies copies of selected files in its personal-profile storage and can restore them after setup. Save any app data separately using the app’s export or sync options.

## Work profile controls

- Clone compatible apps between profiles or install an APK in the work profile.
- Copy selected files in either direction using File Shuttle in Android Files.
- Freeze work apps, unfreeze and launch them, or schedule automatic freezing after the screen locks.
- Allow specific work apps to request a cross-profile connection or provide widgets to the main profile.
- Control cross-profile contacts searching and file picker access, and configure supported managed app restrictions.

For Google Calendar, enable **Allow Connected App Requests** for Calendar in the **Work profile** tab. In the work copy of Google Calendar, go to **Settings → Personal calendars** and follow the connection prompts.

## Build and attribution

The Android application ID is `com.github.keeganwitt.workalcove`. The app and tests are written in Kotlin. To build the debug APK, run `./gradlew :app:assembleDebug` or `.\gradlew.bat :app:assembleDebug` on Windows.

Work Alcove is a fork of [Haven](https://github.com/Kenneth-Cho-InfoSec/Haven), which builds on [Shelter](https://github.com/PeterCxy/Shelter). See [LICENSE](LICENSE) for the GPLv3 terms.
