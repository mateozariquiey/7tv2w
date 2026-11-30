# 7tv2w

**English** · [Español](README.es.md)

An Android app that turns 7TV emotes into WhatsApp sticker packs, static and
animated. You pick emotes from a Twitch channel, from a search across all of
7TV, or from several places at once, to make packs around a theme.

There is a similar app,
[7TV-for-WhatsApp](https://github.com/gthvmt/7TV-for-WhatsApp), but it is
abandoned and crashes on launch on Android 17. It serves as a source of ideas,
without copying its code, which is GPL-3.0.

7tv2w is an independent project. It is not affiliated with or endorsed by 7TV,
Twitch or WhatsApp, and those names are trademarks of their owners. The emotes
belong to the people who made them: the app ships none, it only downloads the
ones you choose to your phone, and what you do with those stickers is up to
you.

## Install

Download the APK from the
[latest release](https://github.com/mateozariquiey/7tv2w/releases) and open it
on your phone. It needs Android 11 or later and WhatsApp installed. The app is
not in any store, so Android will ask you to allow installing from the browser
or file manager you opened it with.

## How it works

```mermaid
flowchart LR
    A[Channel name] --> B[7TV search<br/>name → Twitch ID]
    B --> C[7TV API<br/>channel emotes]
    H[Theme or name<br/>“cat”, “pepe”…] --> I[Search across 7TV<br/>most used first]
    C --> D[Pick emotes<br/>3 to 30 per pack]
    I --> D
    D --> E[Download and convert<br/>512×512 WebP]
    E --> F[Pack saved<br/>on the phone]
    F --> G[“Add to WhatsApp”]
```

Everything happens on the phone, with no server of its own and no accounts.
The app looks up the channel, shows its emotes split into static and animated,
and turns the ones you pick into a pack that stays saved in the app. You can
also search across all of 7TV, which starts with the most used emotes and
searches by name and by tag at the same time. Your picks are kept when you
switch channels or searches, so one pack can mix emotes from several places.
An animated emote can also go into a static pack with the “Include animated
emotes as stills” switch, which uses the still image 7TV keeps of each one
(its first frame). WhatsApp doesn't receive the files: it asks the app for
them when you add the pack and may ask again later, so don't delete packs you
use from the app.

## What WhatsApp requires

Each sticker is a 512×512 WebP with a transparent background, at most 100 KB
if static and 500 KB if animated (with a maximum length of 10 seconds and at
least 8 ms per frame). Packs hold 3 to 30 stickers and a 96×96 icon no larger
than 50 KB, and can't mix static and animated stickers.

## Architecture decisions

- **7TV only.** Twitch's own emotes are left out. Its official API requires
  registering an application and signing in, and 7TV's emotes are enough.
- **No backend.** The 7TV API is public and needs no authentication, so the
  app talks to it directly and there are no secrets to keep.
- **Conversion in Kotlin, no native libraries.** Android can compress an image
  to WebP, but it can't read or write the frames of an animated WebP. An
  animated WebP is a container with a small WebP per frame, so the app takes
  it apart, composes each frame, scales it to 512×512, compresses it again
  with `Bitmap.compress` and rebuilds the container. Measured with real
  emotes, the result is practically the same size as with `libwebp`'s
  animation encoder, and it avoids compiling native code.
- **Animated emotes that don't fit get trimmed.** A long emote or one with a
  lot of motion won't get under 500 KB at 512×512 with any encoder. The app
  first tries lower quality and then drops frames, cuts the animation at 10
  seconds, and if it still doesn't fit it leaves it out of the pack and says
  so.
- **No adult content in search.** When searching across 7TV, the app only
  asks for emotes that 7TV doesn't flag as adult content. A channel's emotes
  are shown as the channel has them.
- **Packs are folders.** Each pack is a folder with its WebP files, the icon
  and a `pack.json`, in the app's private storage. There is no database.

## Code

It's a Gradle project with a single module, `app`, in Kotlin and Jetpack
Compose. The code lives in `app/src/main/java/io/github/mateozariquiey/seventv2w`:

| Package | What it does |
| --- | --- |
| `seventv` | 7TV API client: search channels, list their emotes and search emotes across 7TV. |
| `webp` | Reads and writes the WebP container (the RIFF chunks and the frames). |
| `sticker` | Turns an emote into a sticker and saves packs to disk. |
| `whatsapp` | The `ContentProvider` WhatsApp queries and the add button. |
| `ui` | The screens, in Compose. |

## Building and testing

You need JDK 21 and the Android SDK (platform 36), with `JAVA_HOME` and
`ANDROID_HOME` pointing at them:

```bash
export JAVA_HOME=/path/to/jdk ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk, signed with the debug key
./gradlew assembleRelease          # app/build/outputs/apk/release/app-release.apk, signed with the project's own key
./gradlew testDebugUnitTest        # tests that don't need Android
./gradlew connectedDebugAndroidTest  # tests on a connected emulator or phone
adb install -r app/build/outputs/apk/release/app-release.apk
```

The debug build (`io.github.mateozariquiey.seventv2w.debug`, “7tv2w debug”)
and the release (`io.github.mateozariquiey.seventv2w`, “7tv2w”) can be
installed side by side on the same phone, and WhatsApp treats them as two
different sticker apps.

The tests in `app/src/test` cover the pure logic (the WebP container, parsing
7TV responses and splitting the size budget). The ones in
`app/src/androidTest` need a device, because they use Android's WebP encoder
and the `ContentProvider`.

With more than one device connected over adb, `ANDROID_SERIAL=<device>`
picks which one to install and test on. The test images in
`app/src/test/resources` are generated by `tools/fixtures.py`.

## Signing

The release is signed with a key of its own that never goes into the repo.
Android only installs a new version over one signed with the same key: if the
key is lost, updating the app means uninstalling it, and its packs go with it.
To sign your own build you need a `firma.properties` file with `archivo` (the
PKCS12 keystore), `alias` and `contrasena`, in `~/.local/share/7tv2w/firma/`
or at the path you pass with
`./gradlew assembleRelease -Pseventv2w.firma=/path/firma.properties`. Without
that file, Gradle warns you and the release comes out unsigned
(`app-release-unsigned.apk`), which can't be installed.

## License

The code is released under the [MIT license](LICENSE).
