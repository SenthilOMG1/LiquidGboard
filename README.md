# LiquidGboard

[![Support on Ko-fi](https://img.shields.io/badge/Ko--fi-support%20the%20project-ff5e5b?logo=ko-fi&logoColor=white)](https://ko-fi.com/senthil27)
[![Follow on TikTok](https://img.shields.io/badge/TikTok-%40sen__t__hil-000000?logo=tiktok&logoColor=white)](https://www.tiktok.com/@sen_t_hil)

**Gboard, rebuilt in liquid glass.** A patcher that turns your own copy of Gboard into a keyboard
made of Honor MagicOS 11's real system liquid glass: every key is a lens that refracts the app
behind it, presses swell and wobble under your finger like a drop of water, neighbouring keys
melt into each other when you drag, and every touch is tuned on Honor's Magic Haptics engine.

<p align="center"><img src="media/demo.gif" width="320" alt="LiquidGboard: liquid glass keys, emoji panel and accent picker"></p>

<p align="center"><a href="https://github.com/SenthilOMG1/LiquidGboard/releases/latest/download/LiquidGboard-Installer.apk"><b>⬇ Download the LiquidGboard Installer</b></a> · patches the Gboard already on your phone, no computer needed<br>🧩 Use Morphe? <a href="https://github.com/SenthilOMG1/LiquidGboard-Morphe">Get the LiquidGboard patches for Morphe</a><br>⭐ If you like it, star the repo: it helps other people find LiquidGboard<br>🎬 Made a video of your keyboard? Tag <a href="https://www.tiktok.com/@sen_t_hil">@sen_t_hil</a> on TikTok</p>

> Unofficial and independent. Not affiliated with Google or Honor. This repository contains **no
> Gboard code or APKs**: the patcher modifies a copy of Gboard you obtain yourself. See [NOTICE](NOTICE).

---

## What it does

### Liquid glass everywhere
- **System liquid glass, not a fake blur.** The keyboard slab, every key, every popup and every
  toolbar button uses MagicOS 11's own `HnLiquidGlassMaterial` (refraction, thickness, depth,
  dispersion, edge light), the same material Honor uses for its lock-screen glass. It refracts the
  real pixels of the app you are typing in.
- **Gboard's skin is removed, not covered.** Opaque theme fills, key backgrounds, the nav-bar strip,
  toolbar pills and chips are stripped and replaced by glass. A per-frame guard makes sure Gboard can
  never paint its stock look back over the glass (keyboard switches, refreshes, theme changes).
- **Real window blur.** Honor's window liquid glass blurs everything behind the keyboard, shaped to
  the glass slab, under the per-key lenses.
- **Follows the system.** Settings > Display > Transparency (liquid / frosted, transparency slider)
  drives the glass, exactly like the rest of MagicOS.
- **Labels that adapt to the app behind it.** HWUI colour picking on the window below flips key
  **labels black over bright apps and white over dark ones**. Only the labels change: the glass stays
  the same clear glass whatever is behind it (and whatever Gboard theme is set).
- **Accent picker** (long press) gets a heavier frost so it stays readable on top of other keys; the
  selected accent is a magnifying lens, and the keyboard behind dims so the popup stands out.
- **Enter key** is accent-tinted glass in your Material You colour. Toolbar buttons are round glass.
- Emoji / GIF / sticker panels: glass tabs with a liquid selection lens that slides and stretches.

### On other phones (universal glass)
Phones without MagicOS 11 get LiquidGboard's own glass automatically: clear, see-through glass over the system's
cross-window blur (Android 12+), with every key drawn as its own lens by a GPU shader (Android 13+), liquid merging and a
pressed key that swells under its letter. The Transparency and Frost sliders work on every phone.

**Real refraction (optional, off by default, Android 13+):** the keys bend the app behind them. Android doesn't let a keyboard see other
apps, so this needs [Shizuku](https://github.com/RikkaApps/Shizuku): install and start it, turn on *Bend the app behind the keys* in
Glass options and allow LiquidGboard when Shizuku asks. While the keyboard is open, a small helper then takes pictures of the
app under it. They stay in memory, are never saved or sent, and windows that block screenshots are left out. It rests with the screen
off and in battery saver. It also notices that a finger touches the app, never where, so the picture can wake up in time. So far it has
only been tried on Android 17.

### Pure mode
Just letters, space and return, off by default (LiquidGboard settings > Pure mode). Your Gboard settings come back when you turn it off.
- **The bar above the keys** shows words in equal thirds between two thin lines, without pills. *Smart* keeps it where you write and
  leaves it out for search, web addresses, numbers and passwords; *Always* and *Never* are there too.
- **Learn my first words** (off by default) offers the words you usually start with. They stay on the phone.
- **Hold Q to P** for 1 to 0.
- **Two or more languages:** a globe switches between them, emoji sits beside 123.
- **Emoji and voice move to the navigation bar**, where the hide-keyboard and switch-keyboard buttons were. Hold them for the old
  actions. A floating keyboard carries both in its own bottom bar. Phones without that bar keep the emoji key in the row.
- **Hold 123** for Gboard's toolbar menu: clipboard, translate, one-handed, settings.

### Liquid motion
- **Finger-tracked press.** The key swells under your finger, leans and stretches toward it, then
  springs back with one soft wobble. Real spring physics on the display's frame clock (60-120 Hz),
  retargetable mid-flight, with the shadow lift following the swell.
- **Keys melt together.** Drag deliberately from one key toward its neighbour and the two caps fuse
  into one body (signed-distance smooth-min, the same maths as Honor's `HnFusionView`), the neck
  stretches as you pull and pinches off when you let go.
- **Swipe down on the suggestion bar** to put the keyboard away (setting, on by default).
- **Long-press editing.** Hold A, C, X, V, Z or Y: a glass shortcut appears next to the accents (or above the
  key). Slide onto it and let go for select all, copy, cut, paste, undo or redo. Remap the letters in
  Settings > Typing > Long-press editing.
- **Symbols on keys.** With Gboard's "Long press for symbols" hints on, each symbol sits neatly inside its
  keycap corner, the same size and spot on every key.
- **Seamless navigation bar.** The glass continues under the hide-keyboard and switch-keyboard buttons.
- **AI glow.** While Rambler (voice) or AI Writing Tools are active, a rainbow edge light travels
  around the glass.

### Haptics on Honor's Magic Haptics engine
Every event has its own effect from Honor's tuned effect table:

| Event | Feel |
|---|---|
| Letter | `click_keyboard` press, light reversed "out" tick on release (real key travel) |
| Space / delete / enter | Honor's dedicated keyboard effects |
| Shift / caps lock | crisp tick / two-beat "locked" pulse |
| ?123, ABC, emoji, language | softer thock: a different "room" |
| Held delete | crisp detents that build up the longer you hold; firmer on word jumps |
| Delete on an empty field | a soft "wall" bump |
| Glide typing | a fine tick each time the finger crosses into another letter |
| Liquid merge | thud on join, gear detents while stretching, reversed snap on pinch-off |
| Tabs, chips, voice | landing tick, notice pulse, voice start / end |

Five feel styles (Honor system, crisp, soft, deep, light), strength, and per-key toggles in settings.
On other phones every effect falls back to standard Android haptics (Android 12 primitives, or the
phone's own key click), so the same build works everywhere.

### Smart and private
- **Smart clipboard chips**: copy an OTP, phone number, link or email and a glass chip offers to
  paste / call / open it (right after copying, or for 2 minutes when you open the keyboard later).
- **Rambler and AI Writing Tools** unlocked (Gboard's own features; Rambler needs the dictation split).
- **Hidden Gboard features** with their own switches: grammar check, Smart Compose, inline autofill suggestions,
  split keyboard, and **longer clipboard history** (Gboard's hidden "Keep clipboard history for", up to 24 hours).
- **Google analytics blocked** (installer default): Gboard's usage logging goes to Google through Play
  Services' Clearcut service; the patch points that client at an action nothing answers, so events are dropped
  inside the keyboard. GIF search, voice typing, Rambler and AI Writing Tools keep working (other channels).
- **Privacy defaults**: federated training and usage metrics off; 19 telemetry / debug / training
  components disabled. Logs never contain typed text or clipboard content.
- Installs **next to** Gboard as its own package, so your normal Gboard (and its learned words) stays
  untouched as a fallback.

### What leaves your phone
- **Typing, clipboard, logs:** nothing. The keyboard's log never contains what you type or copy.
- **Google analytics (Clearcut):** blocked by default.
- **Voice typing / Rambler:** Gboard's own voice typing, which can use Google's servers like stock Gboard does.
- **AI Writing Tools:** on-device (AICore) by default; if you switch the AI engine to Google's cloud, the selected
  text is sent to Google.
- **Installer:** one daily check of GitHub's public release list for updates, and the new installer's download from
  GitHub when you tap the update button. Nothing about you is sent.

### More than one language?
Add your languages in **LiquidGboard's** Gboard settings (Languages): it has its own language list, separate from
normal Gboard. If normal Gboard is also turned on in your keyboard list, the 🌐 key cycles through your languages and
then to the next keyboard, which is normal Gboard. Turn normal Gboard off in Settings → Keyboards to stay in LiquidGboard.

---

## Install

Three ways, all use **your own Gboard**. Nothing of Google's is ever downloaded from this project.

### Option A: the Installer app (easiest, on your phone)

1. Download **LiquidGboard-Installer.apk** from the [latest release](https://github.com/SenthilOMG1/LiquidGboard/releases/latest) and install it.
2. Make sure Gboard is installed from the Play Store (any recent version).
3. Open **LiquidGboard Installer** and tap **Install LiquidGboard**. It reads your Gboard, patches it on the
   phone (about a minute), signs it with a key that is created on your phone and never leaves it, and installs it.
4. Turn LiquidGboard on in keyboard settings and switch to it (the installer has buttons for both).

**Rambler voice typing (optional).** Rambler needs Gboard's voice module, which the Play Store doesn't install by
default and which this project can't redistribute. The installer walks you through downloading your exact Gboard
version's APK bundle from APKMirror yourself (one file, about 130 MB) and picks the module out of it.

**Updates.** The installer checks GitHub once a day for a new release (it only reads the public release list) and
notifies you. Install the new installer, open it and tap **Update LiquidGboard** to repatch your keyboard with the
new features; it also offers this when Gboard itself has updated. Your settings stay.

Notes: the installer works with any Gboard version (it finds Gboard's internals by fingerprint, see below). Updates:
open the installer again and tap Reinstall. The signing key lives in the installer, so if you uninstall the
installer you'll have to uninstall LiquidGboard before installing again.

### Option B: build it yourself on a computer

For people who'd rather build everything from source:

```bash
git clone https://github.com/SenthilOMG1/LiquidGboard
cd LiquidGboard
APKEDITOR_JAR=/path/to/APKEditor.jar ./build.sh gboard-18.4.1.985164140.apkm
# -> out/LiquidGboard.apk
```

Options (passed to the patcher):

- `--package com.example.keyboard`: package id of the built keyboard (default `com.liquidgboard.keyboard`)
- `--extra-libs DIR`: a folder containing `lib/arm64-v8a/libdictation_jni.so`, if your input lacks the dictation split

`build.sh` uses the original Python patcher, which targets Gboard **18.4.1.985164140** exactly. The
version-independent engine the installer uses can also be run on a computer:

```bash
javac -cp APKEditor.jar -d engine installer/engine/src/com/liquidgboard/engine/*.java
java -cp APKEditor.jar:engine com.liquidgboard.engine.Main <folder with base.apk + split_*.apk> <helper classes.dex> out.apk [package] [rambler source]
```

To build the installer itself: `installer/build-installer.sh <APKEditor.jar> <helper classes.dex>`.

### Option C: Morphe

If you already use [Morphe](https://morphe.software) Manager, add
[LiquidGboard-Morphe](https://github.com/SenthilOMG1/LiquidGboard-Morphe) as a source and patch Gboard there
([add it in one tap](https://morphe.software/add-source?github=SenthilOMG1/LiquidGboard-Morphe)). You get the same
keyboard, without Rambler voice typing. It supports Gboard 18.4.1, 18.6.3 and 18.8.4, and installs as its own
keyboard, separate from one made with the installer.

### Requirements

- **Full liquid glass needs MagicOS 11** (Honor Magic 8 series and newer). On other Android 12+ phones it falls back
  to a cross-window blur with drawn glass keys, and haptics fall back to standard Android effects.
- Building from source: Java 17+, Python 3, Android SDK (platform 36, build-tools 35+),
  [APKEditor](https://github.com/REAndroid/APKEditor/releases) (its ARSCLib library), apktool 2.9+ for `build.sh`.

## How it works

```
your Gboard ──APKEditor──▶ merged APK ──apktool d──▶ smali
                                                     │  patcher/liquidgboard_patch.py
                                                     ▼
               hooks into Gboard: InputView attach + touch, SoftKeyView background,
               popups, PressEffectPlayer haptics, IME selection updates, flag getter
                                                     │
helper/src (Java) ──javac + d8──▶ classes N.dex ─────┤
                                                     ▼
                     apktool b ─▶ package.py (original compiled layouts kept,
                                  native libs 16 KB aligned) ─▶ apksigner
```

| File | Role |
|---|---|
| `Glass.java` | the glass pass: strips Gboard's skin, glasses slab / keys / popups / toolbar, frame guard |
| `HonorGlass.java` | MagicOS 11 material recipes (body, panel, key, accent, popup, picker, lens) |
| `Goo.java` | finger-tracked spring press and key-to-key liquid fusion |
| `Haptics.java` | touch hub, key classification, Honor named effects + HnHapticPlayer waveforms |
| `LensShader.java`, `LensPaint.java`, `GlassTune.java` | glass on non-Honor phones: the AGSL lens, its paint and the sliders |
| `LiveScene.java`, `LiveShader.java`, `LiveServer.java`, `Shizuku.java` | optional real refraction: pictures of the app behind, through Shizuku |
| `Tint.java` | colour picking of the app behind: black / white adaptive key labels |
| `Prefs.java`, `L.java`, `Perf.java`, `SystemGlass.java` | settings store, private log, Honor animation boost, system transparency |
| `Slider.java`, `AiGlow.java`, `Chips.java`, `Mic.java` | tab lens, AI glow, clipboard chips, dictation state |
| `Flags.java` | Rambler / Writing Tools flag overrides |
| `SettingsActivity.java` | LiquidGboard settings (glass, motion, haptics, AI), linked from Gboard's settings |
| `helper/stubs` | compile-time signatures of Honor's public material API (no implementation) |
| `installer/engine` | the on-device patcher: fingerprints Gboard's obfuscated code, hooks it, edits the manifest and settings with ARSCLib |
| `installer/app` | the Installer app: finds your Gboard, runs the engine, signs with an Android Keystore key, installs |

## FAQ

**Why not just ship the patched APK?** Gboard is Google's code; redistributing it is not ours to do.
The installer patches your own copy on your phone instead.

**Will it work on Gboard updates?** Yes with the installer: it finds Gboard's internals by fingerprint
(stable strings and method shapes), not by their obfuscated names, so a new Gboard is patched the same way.
Tested on 18.4.1, 18.6.3 and 18.8.4 (patching only on 18.8.4). Just open the installer again after Gboard updates.

**My learned words?** LiquidGboard is a separate app with its own dictionary. Gboard's personal
dictionary export / import works.

**Is it safe?** The keyboard gets no new Android permissions. It can ask [Shizuku](https://github.com/RikkaApps/Shizuku) for access, but only
if you turn on real refraction (see above). The other patches only change look, feel and flags. The installer's
network use is a daily check of GitHub's public release list and, only when you tap the update button, the download of
the new installer from GitHub's release file host. Neither sends anything about your phone. Rambler's voice module is only
accepted from a file signed by Google, the same certificate as your installed Gboard. Read the patcher and helper:
it is all here.

## Support

LiquidGboard is free and open source, built and tested on a phone. If it made your phone feel nicer,
you can buy me a coffee on **[Ko-fi](https://ko-fi.com/senthil27)** ☕. It keeps the builds and fixes
coming. Feature requests in the message are welcome.

## Credits

Made by Senthil & Miya.

- **PixelBoard** (Akshay Kadam): its work showed which Gboard flags unlock Rambler and AI Writing Tools, and how
  to get past Gboard's signature check. LiquidGboard is built from stock Gboard and contains no PixelBoard code.
- **ARSCLib / APKEditor** (REAndroid): the APK, resource and dex engine behind the installer (Apache-2.0).
- **liquid-glass-studio** (iyinchao): the edge-lighting model of the universal glass (MIT).
- **[rctyt](https://github.com/rctyt)**: testing, bug reports and screenshots behind many of the fixes (key borders,
  popups, light theme, foldables). Thank you!
- **apksig** (Android Open Source Project): signing and signature checks in the installer (Apache-2.0).
- **Liquid-Glass-Android** (pandadog / QWEA0): the universal shader adapts its glass maths (MIT).

Licence texts for bundled third-party code are in [licenses/](licenses).

## License

GPL-3.0 for the code in this repository. See [LICENSE](LICENSE) and [NOTICE](NOTICE).
