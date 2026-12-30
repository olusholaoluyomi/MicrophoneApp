# Phone Mic PA

Turns an Android phone into a live microphone for a Bluetooth speaker. Made for small gatherings that have a speaker but no mic.

![App screens](docs/screens.png)

The picture above is rendered from the app's own drawing code, not captured on a phone.

## Install

Download `android/PhoneMicPA.apk` on a phone with Android 6 or newer and open it. Pair the speaker in Bluetooth settings first.

## Use

- Tap the blob to go live, and tap again to stop.
- Top slider: mic level. Bottom slider: echo guard. Raise it if you hear repeats, lower it if words get cut off.
- Stand behind the speaker and hold the phone close to your mouth.
- Bluetooth adds a short delay that the app cannot remove.

## What is in here

| Folder | What it is |
| --- | --- |
| `android/` | The current Android app (Java, no libraries). `android/PhoneMicPA.apk` is ready to install. |
| `mobile/` | The React Native version for Android and iPhone. New, and not yet tried on a real phone. |
| `mobile/modules/live-mic/` | The sound engine. Its Android code is shared by both apps. |

| Sound file | Job |
| --- | --- |
| `android/.../LiveMic.java` | Android: mic to speaker, on separate threads, with a buffer that grows if sound breaks |
| `android/.../EchoRemover.java` | Android: learns the speaker's delay and removes its sound from the mic |
| `android/.../HowlBreaker.java`, `VoiceFilter.java` | Android: stops howling, cuts rumble, limits loud peaks |
| `ios/LiveMicEngine.swift` | iPhone: mic to speaker |
| `ios/MicCore.c` | iPhone: the same echo remover, howl breaker, filter and buffering. Keep it in step with the Java files |

Hold the speaker name while live to see the echo delay it has learned and how many gaps there have been.

## Release builds from `mobile/`

Each push that changes `mobile/` also starts the **Build apps** workflow in the Actions tab. It makes a test APK and checks that the iPhone app compiles.

For store releases, use Expo's cloud build, which needs a free Expo account and no Mac:

```bash
cd mobile
npm ci
npx eas-cli@latest build --profile production --platform ios      # needs a paid Apple Developer account
npx eas-cli@latest build --profile production --platform android  # for Google Play
npx eas-cli@latest build --profile preview --platform android     # an APK to install directly
```

The React Native app uses the same app ID as `android/PhoneMicPA.apk` but a different signing key, so uninstall one before installing the other. Expo Go cannot run it, because it has its own sound engine.

Apple does not let apps open Bluetooth settings directly, so on iPhone the app shows a short instruction instead.

## Build the current Android app

On Ubuntu 24.04:

```bash
sudo apt install openjdk-21-jdk-headless aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 python3-pil unzip espeak-ng
bash android/build.sh
```

This also runs the sound tests on generated speech. If `android/key.jks` is missing, a new signing key is made, and phones must uninstall the old app first. Keep the key private and out of this repository.
