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

## Code

This is a native Android app in Java with no third-party libraries. It is not React Native and does not run on iOS.

| File in `android/src/com/simplepa/phonemic` | Job |
| --- | --- |
| `LiveMic.java` | Sends the phone mic to the speaker |
| `VoiceFilter.java` | Cuts rumble and limits loud peaks |
| `EchoGuard.java` | Mutes the returning speaker sound |
| `Scene.java`, `Geometry.java` | Animation, drawing and layout, with no Android code |
| `StageView.java`, `CanvasPen.java` | Connects the scene to Android touch and drawing |
| `MainActivity.java` | Permissions, Bluetooth and start/stop |

## Build

On Ubuntu 24.04:

```bash
sudo apt install openjdk-21-jdk-headless aapt apksigner zipalign dalvik-exchange android-sdk-platform-23 python3-pil unzip
bash android/build.sh
```

The script runs the sound tests, renders preview pictures into `android/out`, and builds `android/PhoneMicPA.apk`.

If `android/key.jks` is missing, the script creates a new signing key. Android only updates an installed app when the key matches, so after a build with a new key, uninstall the old app first. Keep the key private and out of this repository.
