# VeraDroid

[简体中文](README.md) · **English** · [日本語](README.ja.md)

VeraDroid is an independent open-source project that runs a slimmed-down Android 7.1 on a jailbroken Kindle. Android shares the Kindle's Linux kernel but lives in its own rootfs and container, so the Kindle's system partitions are never replaced or modified, and you can go back to the stock Kindle with one tap.

Website and install guide: <https://veradroid.wenjin.jp/?lang=en>

> VeraDroid is an independent open-source project. It is not affiliated with, endorsed by or sponsored by Amazon, nor with the Véra jailbreak project or its authors. "Kindle" is a trademark of Amazon.com, Inc. or its affiliates. This repository contains no Amazon firmware, kernel image, kernel module or any file extracted from Amazon software.

## What it does

- **VeraHome**: a home screen built for e-ink, with settings, a library, a built-in reader (EPUB / MOBI / AZW3 / TXT), reading stats and a vocabulary list.
- **E-ink display engine**: four refresh modes (balanced, best grayscale, fastest, A2), partial refresh without full-screen flashes, and per-app whitening, darker text and refresh settings.
- **App and Font Store**: e-ink friendly apps such as WeChat Read (e-ink edition), KOReader and Legado, plus 21 open-source SIL OFL fonts.
- **Sending books**: web transfer over your local network, send by email, or copy over USB. Link a Kindle by scanning a QR code with your phone; one account can manage up to 5 Kindles.
- **VeraIME keyboard**: a Pinyin keyboard with large keys that doesn't flash on e-ink.
- **Battery friendly**: Android is frozen after 30 seconds of inactivity. When you go back to the Kindle, the container stops completely and uses no power in the background.
- **Incremental updates**: over-the-air updates from inside the system keep your data, library and installed apps.
- **Languages**: the interface is available in Simplified Chinese, English and Japanese (Me › Mode › Language).

## Supported models

| Series | Models | Package |
|---|---|---|
| 5.x kernel (pw6) | KPW6, KPW7, Kindle 2026 (KT7), Colorsoft, Scribe 3 / Scribe Colorsoft | `VeraDroid.zip` |
| 4.9 kernel (k49) | KPW5, KT5 (2022), KT6 (2024), Scribe 1 / 2 | `VeraDroid-Experimental.zip` |
| 3.0 / 4.1 older models (legacy) | KPW2 / 3 / 4, Voyage, KT4 (2019), Oasis 1 / 2 / 3 | `VeraDroid-Legacy.zip` |

For older Kindles with 256 MB or 512 MB of memory, if you only read in WeChat Read, the lighter **VeraDroid Mini** is a better fit.

## Installing

You need a jailbroken Kindle first (Véra, WinterBreak and others; see the jailbreak guide on the website).

1. Pick your model on the website, download the package and unzip it to get the `.sh` script.
2. Connect the Kindle to a computer and copy the script into `documents/` on the Kindle (older KUAL jailbreaks use `extensions/` instead).
3. Unplug, connect to Wi-Fi and tap "VeraDroid" in the Kindle library. Installation takes about 2 minutes and ends on the VeraDroid home screen.

If the download is slow, use the offline package from the website: put the `.tar.gz` file in the root of the Kindle drive as it is, without unpacking it. Step-by-step instructions and troubleshooting: <https://veradroid.wenjin.jp/install?lang=en>.

## Safety

- Kindle system and boot partitions are never overwritten, and no unverified kernel is flashed.
- Anything that changes the system is backed up first, and a complete uninstaller is provided.
- If Android fails to start, the Kindle interface is restored automatically.
- Everything can be diagnosed over SSH or from a terminal on the Kindle.

## Repository layout

| Directory | Contents |
|---|---|
| `host/` | Programs that run on the Kindle, one tree per series (`pw6` / `k49` / `legacy`): starting and stopping the container, freeze and resume, display, input, network, updates |
| `android/` | AOSP 7.1 device configuration and patches; `android/packages/VeraHome` (home screen) and `VeraIME` (keyboard) |
| `display/` | Display bridge: SurfaceFlinger output to the e-ink panel (format conversion, dithering, partial refresh, rotation) |
| `input/` | Touch and buttons into Android, global gestures |
| `kual/` | KUAL menu entry |
| `cloud/` | Website and update service (FastAPI) |
| `tools/` | Build, packaging and test tools |
| `tests/` | Test scripts |
| `docs/` | Design and development notes (in Chinese; `docs/i18n.md` describes how translations work) |

## Contributing translations

The interface is written in Chinese and translated by looking up the Chinese text. Translations live in `android/packages/VeraHome/assets/i18n/en.txt` and `ja.txt` (one `Chinese<TAB>translation` per line) and in `cloud/i18n/en.json` / `ja.json` for the website. `tools/i18n/extract.py stats` shows what is still missing. See `docs/i18n.md` for the glossary and style rules.

## License

VeraDroid's own code is released under the GNU GPL, version 3 or any later version (see `LICENSE`). Third-party components and their licenses are listed in `NOTICE` and `THIRD_PARTY.md`. This repository contains source code only: no prebuilt binaries, APKs, fonts or system images.
