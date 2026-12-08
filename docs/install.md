# How to install Bipo on a phone

Bipo turns an old Android phone into a small desk robot: glowing eyes, emotions,
Russian voice commands, face tracking. No computer is needed to install it.

*По-русски: [install.ru.md](install.ru.md)*

## What you need

- Android **8.0** or newer (almost any phone from 2017 on).
- About **300 MB** of free space.
- Wi-Fi once, to download the APK (Bipo works offline after that).
- A Russian text-to-speech voice. Most phones already have it (Google Speech Services).
- A stand and a charger if Bipo is going to live on the desk.

No SIM card or Google account is needed.

## Install

1. **Download the APK.** On the phone open the
   [Releases](https://github.com/JuliusSmith-eng/bipo-robot/releases/latest) page
   and tap `bipo-<version>.apk` (about 70 MB).

2. **Allow the install.** Android says installs from this source are blocked.
   Tap **Settings**, turn on **Allow from this source** for the browser, go back.

3. **Install and open Bipo.** If Google Play Protect warns about an unknown app,
   tap "More details" → "Install anyway". Bipo is not from a store, so the warning is normal.

4. **Grant permissions:**
   - **microphone**, to hear commands;
   - **camera**, to follow your face with its eyes.

   You can refuse either: without the microphone it ignores voice, without the camera
   it does not follow faces, everything else works.

5. **Wait 15–20 seconds on the first start.** The speech model is unpacked once.
   Then Bipo says its name and asks for yours.

6. **Introduce yourself.** Type your name and tap "Готово" (Done).

Call it by name: **"Бип!"** (Beep), then say a command.

## Keep Bipo on the screen

Make Bipo the home screen, so the phone shows Bipo after a restart and after the Home button.

1. Tap **⚙** in the top right corner → **"Выбрать главный экран"** (Choose home screen).
2. Pick **Бипо** → **Always**.

Also useful:

- **Turn off the lock screen:** Settings → Security → Screen lock → None.
  Otherwise Bipo appears after a restart only once you swipe.
- **Keep the phone charging.** Bipo keeps the screen on.
- **Huawei, Xiaomi and similar:** if Bipo closes by itself, find "App launch" or
  "Battery saver" in settings and allow Bipo to run in the background.

## Voice commands

Bipo understands Russian. Start with its name: **«Бип»**, **«Биби»** or **«Робот»**.
For 10 seconds after the name it listens to commands without the name.

| Say | What happens |
|---|---|
| привет / пока (hi / bye) | happy / sad |
| молодец / плохой робот (good / bad robot) | remembers praise or scolding |
| танцуй (dance) | dances |
| смотри на меня (look at me) | looks at you |
| который час (what time is it) | shows the clock |
| повтори (repeat) | listens to a phrase and repeats it in its own voice |
| скажи что-нибудь (say something) | says a learned word |
| как меня зовут (what is my name) | says your name |
| тихо (quiet) | goes silent |
| спокойной ночи (good night) | night mode until morning |

Touch works too: tap — happy, hold a finger — purrs, shake — dizzy.

**Music.** Play music with a beat nearby: after 5–6 seconds Bipo dances in time. While music
plays it does not listen to voice commands. Tap the screen 4 times quickly to stop the dance
for 2 minutes.

**Loud sound.** On a clap or a loud noise Bipo startles, looks around and searches for a face
with the camera. A phone has one microphone, so Bipo cannot tell where a sound came from.

## Night and exit

- **Night mode:** say «спокойной ночи» or ⚙ → «Ночной режим». The screen goes dark,
  microphone and camera turn off. Bipo wakes up by itself in the morning (7:30 by default,
  ⚙ → «Просыпаться»). Touch the screen to wake it earlier.
- **Exit:** ⚙ → **«Выход»**. Bipo shuts down completely and Home opens the normal launcher
  again. Tap the Bipo icon to bring it back.

## Update

Download the new APK from Releases and install it over the old one. Bipo's memory
(your name, mood, learned phrases) is kept. If Home opens the normal launcher after the
update, choose Bipo as the home screen again (⚙ → «Выбрать главный экран»).

## Troubleshooting

- **Bipo is silent.** Open ⚙ and look at the «Голос» (voice) line. If there is no voice:
  ⚙ → «Настройки Android» → Language & input → Text-to-speech → choose Google and
  install the Russian voice.
- **It does not hear commands.** Check the microphone permission: Settings → Apps → Бипо →
  Permissions. Say the name first, then the command, not too fast.
- **It does not follow faces.** ⚙ → «Слежение за лицом» must be on. Some phone cameras
  cannot detect faces: the «Камера» line in the menu shows it.
- **The update does not install** ("App not installed"). The APK is signed with another key.
  Uninstall the old Bipo and install again (its memory is lost).

## Uninstall

⚙ → «Выход», then Settings → Apps → Бипо → Uninstall.

## With a computer (optional)

You can remove preinstalled apps to free memory and background work: see `scripts/debloat.sh`.
It needs ADB and USB debugging. The list was made for a Huawei Y5 2018, check it for other
phones. `debloat.sh restore` brings everything back.
