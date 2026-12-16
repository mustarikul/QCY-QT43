# QCY QT43

A lightweight, Material You (Material 3) Android companion app built specifically for **QCY QT43** earbuds.

## Why this exists

Inspired by [PairFree](https://github.com/Omega-Destroyer/PairFree), this project started after noticing two things when using generic open-source earbud apps with the QCY QT43:

1. **Heavy Bass & hardware presets**: On JieLi RCSP-based QCY QT43 earbuds, the official QCY app selects EQ presets by sending a 1-based hardware preset ID (`0x01`–`0x06`) so the earbuds' DSP loads its internal curve (for example, Heavy Bass uses `[+2, -11, 0, -3, +2, +5, +7, -11, -8, 0]`). Sending clamped `±6` dB custom EQ values instead makes presets sound completely different.
2. **Single-model simplicity**: Instead of supporting dozens of brands and models, this app focuses solely on the QCY QT43 with a clean Material You 3 interface that follows your Pixel's wallpaper palette and themed icon guidelines.

## Features

- **Auto-connect** on launch over BLE GATT (JieLi RCSP)
- **Home**: Left/Case/Right battery levels, active EQ preset, and Game mode toggle
- **Sound**: Hardware EQ presets (`Default`, `Pop`, `Heavy Bass`, `Rock`, `Soft`, `Classic`), 10-band Custom EQ (`±6` dB) with live curve preview, and Left-Right balance slider
- **Controls**: Remap Left & Right earbud gestures (`Single tap`, `Double tap`, `Triple tap`, `Touch and hold`)
- **Device**: Sleep mode, Voice prompt volume, Timed power off, and Power off

## Screenshots

| Home | Sound | Controls | Device |
| :---: | :---: | :---: | :---: |
| ![Home](docs/screenshots/home.png) | ![Sound](docs/screenshots/sound.png) | ![Controls](docs/screenshots/controls.png) | ![Device](docs/screenshots/device.png) |

## Acknowledgements

- [PairFree](https://github.com/Omega-Destroyer/PairFree) for the inspiration and protocol groundwork.
