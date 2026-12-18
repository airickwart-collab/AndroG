# AndroG

Tune and listen to your guitar playback, no amp.

## MIDI Deck

A native Android controller with customizable MIDI note buttons and CC faders.

## USB MIDI connection

This app sends to USB MIDI endpoints exposed by Android. Connect the phone to the PC, select the USB MIDI endpoint in the app, and hold a button or move a fader to send MIDI. The Android device must expose USB MIDI gadget/device mode to the PC; support depends on the phone and its system software, and an app cannot enable that mode on devices that lack it.

Controls are stored locally. Buttons send Note On while held and Note Off on release. Faders send Control Change (CC) values from 0 to 127.

## Build and download

GitHub Actions builds a debug APK on every push. In the repository, open **Actions**, select **Build Android APK**, open the latest successful run, and download the **MidiDeck-APK** artifact. The workflow installs Android SDK 35 and builds with the checked-in Gradle wrapper.
