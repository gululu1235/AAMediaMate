# AAMediaMate

<div align="center">
    <img alt="LOGO" src="app\src\main\res\drawable\app_icon.png" width="200" height="200" />
</div>

**AAMediaMate (Android Auto Media Mate)** is a media bridge tool designed for Android Auto. It syncs the currently playing music information from your phone to your car screen, supports basic playback controls, and offers optional lyrics display.

This app and its README were written with the help of ChatGPT, and the logo was generated using Gemini.
---
It's official now -- AAMediaMate is public available in [Google Play](https://play.google.com/store/apps/details?id=com.gululu.aamediamate&pcampaignid=web_share). Enjoy :)
---

## 📱 Features

- 🛰️ **Bridge Music Apps** that do *not* natively support Android Auto (e.g., QQ Music, NetEase Cloud Music)
- ⏯️ **Basic Controls**: Play, Pause, Next, Previous
- 🎤 **Optional Lyrics Display**, shown as song title scroll text on Android Auto
- 📱 **Phone Interface** for managing lyrics cache and settings

---

## ⚠️ Usage & Limitations

### Tesla browser display (experimental)

Open **Settings → Tesla browser display** and enable it manually; it is off by default. Grant notification access, enable the phone hotspot, connect the car, then open the displayed address and enter the six-digit pairing code. The page shows artwork and large scrolling lyrics from the music app on your phone, with font size, artwork, auto-follow, and lyric-delay settings. Audio continues through the existing output, such as Bluetooth.

To test private-address restrictions, stop sharing, enable **Local virtual address (experimental)**, start sharing and approve the Android VPN prompt. After binding, use `http://100.127.77.1:8765` (or the selected port) from a car connected to the phone hotspot. This creates a local interface with a single-host route, without a remote VPN, DNS, certificates or cloud relay. Only one Android VPN can be active. Stopping sharing or revoking permission releases the interface; it never restarts automatically.

Hotspot routing to this interface and Tesla HTTP support still require vehicle testing. This mode does not solve any HTTPS requirement. The separate offline compatibility option discovers existing CGNAT/CLAT addresses instead of creating one. The phone-only preview is not a car address. Per-address TCP/page/pairing/stream stages and `Tesla` diagnostic logs help locate failures; a listener starting is not evidence of vehicle connectivity.

Stopping sharing or resetting pairing disconnects viewers. Codes expire after ten minutes or one successful pairing. Running state and credentials are never restored from backups. This feature works independently of Android Auto and does not read the car's native music player.

- This app is primarily designed to **bridge music apps that don't support Android Auto**, such as Youtube, QQ Music, NetEase Cloud Music.  
  It can still work with apps that already support Android Auto (e.g., YouTube Music) by disabling "Ignore Native Android Auto Players" in settings.

- The app uses notification listeners and media session APIs to extract playback info. Please make sure the necessary permissions are granted, or the app will not work properly.
- **Enable Unkown source for Android Auto is required if you use APK to install this app**
---
## How to Enable Unknown Sources in Android Auto

To use apps outside the official Play Store in Android Auto (for example, a custom media bridge app), you need to enable **Unknown Sources** first. Follow the steps below:

---

### 1. Enable Developer Mode
1. Open the **Android Auto app** (search for "Android Auto" in your phone settings).
2. Scroll to the bottom and find the **Version** section.
3. Tap the **Version number 10 times** until you see the message **“Developer mode enabled”**.

---

### 2. Enter Developer Settings
1. Go back to the **Android Auto settings** main screen.
2. Tap the **three-dot menu (⋮) → Developer settings**.

---

### 3. Turn on Unknown Sources
1. In Developer settings, find the option **“Unknown sources”**.
2. Toggle it **ON**.
3. Restart the Android Auto app.

---

## ⚠️ Safety Notice

🚗 **Do NOT use the lyrics display feature while driving.**  
Please use it only when parked or as a passenger to ensure road safety.

---

## ⚙️ Lyrics Configuration

AAMediaMate supports three lyrics sources. You can enable, disable, and reorder them in the app settings.

### 1️⃣ LRCLib (Default)

A free, open-source synced lyrics database. No configuration required — recommended as the default.

---

### 2️⃣ Spotify (via [RapidAPI](https://rapidapi.com/nguyenmanhict-MuTUtGWD7K/api/spotify-web-api3))

**Setup Instructions:**

1. Visit the [RapidAPI Page](https://rapidapi.com/nguyenmanhict-MuTUtGWD7K/api/spotify-web-api3)
2. Register or log in to your RapidAPI account
3. Copy your `X-RapidAPI-Key`
4. Paste it into the Spotify provider settings in AAMediaMate

**Note:** Free quota is limited.

---

### 3️⃣ [LrcApi](https://github.com/HisAtri/LrcApi/blob/main/README_EN.md)

A community-provided open-source lyrics API with good Chinese lyrics support.
No API key required, but you need to manually configure the API URL. See the [LrcApi docs](https://github.com/HisAtri/LrcApi/blob/main/README_EN.md#public-api) for public API endpoints or self-hosting instructions.

For self-hosted instances with authorization enabled, set the **Authorization Token** field in the provider settings. The token is sent as-is in the `Authorization` HTTP header:
```
Authorization: <your-token>
```

---

## 🛠️ How to Use

1. Download the APK from the [Releases Page](https://github.com/gululu1235/AAMediaMate/releases)
2. Grant notification listener permission (you will be prompted on first launch)
3. Open the app on your phone to view current playback information
4. On Android Auto, select AAMediaMate as the media source
5. Play music in any supported app — AAMediaMate will automatically sync metadata and cover art

---

## 📂 Download APK

Go to the [Releases Page](https://github.com/gululu1235/AAMediaMate/releases) to download the latest APK.  
(Browser recommended. Please ensure “Install from unknown sources” is enabled in your device settings.)

---

## 📄 License

This project is open-sourced under the [Apache License 2.0](LICENSE). Contributions and forks are welcome!

---

## 🙏 Acknowledgments

- [ChatGPT](https://chatgpt.com/)
- [Gemini](https://gemini.google.com/app)
- [Spotify Lyrics via RapidAPI](https://rapidapi.com/nguyenmanhict-MuTUtGWD7K/api/spotify-web-api3)
- [LrcApi by @HisAtri](https://github.com/HisAtri/LrcApi)

---

## 📷 Screenshots

### Android Auto Lyrics Display
<div align="center">
<img src="screenshots/%5BEN%5DAndroidAuto_Player.png" alt="Android Auto Player" width="600">
</div>

### Mobile App Main Screen
<div align="center">
<img src="screenshots/%5BEN%5DMain.jpg" alt="Main Screen" width="400">
<img src="screenshots/%5BEN%5DSettings.jpg" alt="Settings" width="400">
</div>

### Lyrics Manager
<div align="center">
<img src="screenshots/%5BEN%5DLyricsManager.jpg" alt="Lyrics Manager" width="400">
<img src="screenshots/%5BEN%5DLyricsEditor.jpg" alt="Lyrics Editor" width="400">
</div>

---

Feel free to submit issues or feature requests!
