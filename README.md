<p align="center">
  <img src="icons/icon-512.png" width="128" height="128" alt="IPA Backup App Icon">
</p>

<h1 align="center">IPA Backup for Android</h1>

Back up the apps on an old iPod Touch, iPhone or iPad to your Android phone over a USB cable,
with no computer, no root on the phone, and no jailbreak needed on the iOS device. See Device support 
section below for which iOS versions are supported.

## Highlights

**Backup** Apps (and their data), Music, Photos, Synced Videos (untested), Podcasts, Audiobooks (untested),
Voice Memos, Books, Home Screen Layout and Wallpapers

*If your device is jailbroken,* **backup** Messages, Contacts, Notes, Calendars, Safari Bookmarks/Reading 
Lists/History, Call/FaceTime History, and a Cydia Installed Package List.

**Restore** backed up Apps (and any ipa if AppSync is installed on your device) (with or without their data),
**add/restore** Music, **add/restore** Books, and **restore** a previously backed up Home Screen Layout

**Backup** and **restore** Music Library Database files and Album Artwork. Option to **compress** your 
Album Art, bringing any jpg to 75KB or lower (huge space saver). **Add or replace** Album Artwork for tracks 
already on the iPod.

Includes a **File Browser** to view, copy, move, rename, delete, or copy to/from your Android device any file
(if jailbroken), or any file that a PC could see otherwise.

**Install** modern Certificates to make web browsers somewhat usable.

**Install** .deb packages to be managed by Cydia after install. *AppSync* and *mobileterminal* are included 
as sample .deb. Also optionally **add** to Cydia my repo that mirrors some packages.

## Disclaimer

**Use at your own risk.** This software is provided "as is", without warranty of any kind, express or
implied. It talks to your device using undocumented Apple protocols and can write to, rename and delete
files on it, including system and media library files. Anything can go wrong: lost or corrupted data, apps
or music that stop working, a device that needs restoring. The authors and contributors are not responsible
or liable for any damage, data loss or other harm that results from using it. Keep your own backups.
See [LICENSE](LICENSE) for the full terms.

This project is not affiliated with, endorsed by or supported by Apple Inc. iPod, iPhone, iPad, iOS,
iTunes and iBooks are trademarks of Apple Inc.

## Screenshots

<p>
  <img src="docs/screenshots/main.png" alt="Main screen" width="30%">
  <img src="docs/screenshots/backup-running.png" alt="Backing up apps, with progress and Stop" width="30%">
  <img src="docs/screenshots/dark-mode.png" alt="Dark mode" width="30%">
</p>

## Download

Get the latest .apk from [Releases](https://github.com/dannyhand/ipa-backup/releases)

Optional: [Add IPA Backup to Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22us.dannyhand.ipabackup%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fdannyhand%2Fipa-backup%22%2C%22author%22%3A%22dannyhand%22%2C%22name%22%3A%22IPA%20Backup%22%7D)

## Features

- **Back up apps as `.ipa` files** to `Download/IPA Backup/`, one at a time or all at once
- **Skips apps you've already saved**, so reruns only pick up what's new (✓ marks saved apps)
- **Optional app data backup:** each app's `Documents/` and `Library/` (saves, settings) as a separate `… data.zip`
- **Restore:** install `.ipa` backups (or any `.ipa` on the phone) back onto a device, optionally with
  their app data, or restore just the app data into apps that are already installed. App Store apps need
  the Apple ID that bought them, or a jailbroken device with AppSync.
- **Clean up:** finds and deletes leftovers from interrupted transfers: app archives, unfinished
  installs, partly uploaded files and half-copied books on the device, unfinished saves and temporary files on the phone
- **Add books** (EPUB or PDF) to iBooks: over USB, copied in like an iTunes sync, or over Wi-Fi via Safari's
  "Open in iBooks"
- **Save the activity log** to Download/IPA Backup/Logs
- **Uninstall apps**, with a warning for any that aren't backed up
- **Auto-backup:** optionally backs up new or updated apps as soon as the device is plugged in
- **Full backup:** an iTunes-style backup (settings, app data, Camera Roll, messages, contacts and more) using
  the same service iTunes uses, saved as a normal backup folder in `Download/IPA Backup/Backups/<UDID>` that
  iTunes or iMazing on a computer can restore. Later backups only copy what changed. Needs Android's
  "All files access" permission, because the device renames and deletes files in that folder as it works
- **Device info:** model, iOS, serial, storage, battery charge and health (cycle count and capacity where
  iOS reports them), jailbreak status, saved as text
- **Power:** restart, shut down or sleep the device
- **Home screen:** save the icon and folder layout and restore it later; save the wallpapers as PNG
  (lock screen wallpaper needs AFC2)
- **System log:** live device console with a filter, saveable as text
- **Crash reports:** browse and save the device's crash logs
- **Cydia packages** (AFC2): installed tweaks and repos as HTML plus a plain list for reinstalling
- **Safari and call history** (AFC2): added to the Contacts & Notes export as readable HTML
- **Playlists:** export the device's playlists as .m3u files that point at the saved songs (and
  optionally save any of their songs that aren't saved yet)
- **Music library backup:** zips the music library database (iTunesDB/iTunesCDB, iTunes Library.itlp or
  MediaLibrary.sqlitedb, whichever the iOS version uses) and optionally the artwork. Restore copies the
  files under temporary names first, keeps the current ones as .backup, then swaps them in
- **Artwork:** back up or restore just the album artwork, and shrink oversized covers to 75 KB or less
  to free space on the device (identical covers are compressed once)
- **Find unused artwork** (Album Art): finds cover files no song, album or anything else in the library uses (often left
  behind by deleted or replaced songs) and backs them up and/or deletes them; the log confirms every song still has its cover file
- **Add or replace covers** (Album Art): give an album already on the device a new cover, from an image on
  the phone or from the covers inside its song files, through the device's own sync service
- **Loaded music library:** the library database is read once and reused until it changes on the device
  (Load, Reload and Clear under the Library header)
- **Install Packages** (jailbroken, AFC2, Cydia): installs AppSync Unified (bundled, the official 116.0
  rootful package), MobileTerminal 520-2 (bundled) or any Cydia `.deb` from the phone, by copying it into Cydia's AutoInstall folder and
  restarting. Warns about conflicts, missing dependencies and rootless packages first
- **Moist Repo** (jailbroken, AFC2, Cydia): adds the Moist repo (`http://cydia.dannyhand.us/`) to Cydia's
  sources as its own `moist.list`, or removes it again. Refresh Sources in Cydia afterwards.
- **Root certificates:** fixes Safari's "certificate for this server is invalid" on old iOS by installing a
  profile of current root certificates (Let's Encrypt, Google, DigiCert, Sectigo and others), over USB or
  from Safari over Wi-Fi. Also warns if the device's date is wrong, which causes the same error.
- **Jailbroken devices (AFC2):** if archiving fails, the app bundle is copied straight from the filesystem.
  **Browse files** shows the whole filesystem and saves any file or folder.
- **Non-jailbroken devices:** Browse files shows the media folder (`/var/mobile/Media`)
- **Upload files** from the phone into the folder you're browsing. Existing files are never overwritten.
  Rename, copy, move and delete files and folders too (hold one to select)
  Music and photos copied this way don't show up in the iPod's Music or Photos apps.
- **Music:** browse the iPod's music library by artist, title and album, search it, and copy songs as
  `Artist - Title.mp3` to `Download/IPA Backup/Music/`. Song info from the iPod's library (title, artist,
  album, album artist, genre, composer, year, track/disc) is written into the files, since iTunes strips it.
- **Photos & videos:** browse the camera roll (`DCIM`) as a thumbnail grid, preview full-size or play,
  and save originals (with their dates) to `Download/IPA Backup/Photos/`
- **Voice Memos:** saved with their recording date and label as the file name, tagged for music players
- **Books:** iBooks EPUBs (repackaged into valid `.epub` files) and PDFs, named `Author - Title`
- **Synced Videos:** movies, TV shows and music videos; **Other Audio:** podcasts, audiobooks, iTunes U and
  ringtones. Each saved to its own folder with readable names
- **Contacts, Notes, Bookmarks & Calendars** (jailbroken devices with AFC2): contacts as `.vcf`, notes as
  HTML plus a zip of text files, bookmarks and Reading List as a browser-importable HTML file, and one
  `.ics` per calendar
- **Messages** (AFC2): iMessage/SMS conversations as a readable chat-bubble web page with names from your
  contacts, plus an optional zip with a page per conversation and the photos/attachments
- Your apps stay installed on the device. The archive is made with `SkipUninstall`.

## Requirements

- An Android phone with USB host (OTG) support, Android 7.0 or newer
- A USB OTG adapter and an Apple 30-pin or Lightning USB cable
- An iOS device on **iOS 8 or older**. Apple removed app extraction in iOS 9.
  On newer iOS, only jailbroken devices with AFC2 can back up apps (via the fallback).

## Usage

1. Connect the iOS device to the phone and open IPA Backup (or accept the "open with" prompt).
2. Tap **Back Up Apps**. The first time, unlock the device; the app pairs with it like a computer would.
3. Pick apps, or tap **Back up all**.

## Notes

- **App Store apps stay FairPlay-encrypted** to the Apple ID that bought them. A backup reinstalls on
  devices signed into that account, or on jailbroken devices with AppSync. This app does not remove DRM.
  Only back up apps you own.
- The device needs free space for one archive at a time (about the app's size).
- Pairing records are stored in the app's private storage. If you reset the device, the app pairs again automatically.

## How it works

A from-scratch Kotlin implementation of the protocols iTunes uses, talking to the device through
Android's USB Host API:

| Layer | What it does |
|---|---|
| `usb/` | Claims the device's usbmux USB interface (class FF/FE/02) |
| `mux/` | usbmux v2: multiplexed TCP-like connections to services on the device |
| `lockdown/`, `pairing/` | lockdownd: pairing (root/host/device certs), TLS session via BouncyCastle |
| `instproxy/` | installation_proxy: Browse, Archive, RemoveArchive |
| `afc/` | Apple File Conduit: read files and folders; zips trees |
| `housearrest/` | house_arrest: access an app's sandbox for data backups |
| `plist/` | XML and binary property lists |
| `springboard/` | springboardservices: app icons |
| `music/` | Music library readers: `iTunesDB`/`iTunesCDB` (iPhone OS 1–2), `iTunes Library.itlp` (3–4), `MediaLibrary.sqlitedb` (5+) |
| `util/AudioTagger` | Writes MP4 (ilst) and ID3v2.3 tags; keeps audio data byte-identical |
| `photos/`, `util/ExifThumb` | Camera roll listing; thumbnails from the EXIF preview in each photo's first few KB |
| `media/` | Voice Memos (`Recordings.db`) and iBooks (`Books.plist`) readers |
| `personal/` | AddressBook → vCard, Notes → HTML/text, Safari `Bookmarks.db` → bookmark HTML, Calendar → .ics, `sms.db` → HTML |
| `util/CgbiPng` | Converts Apple's "CgBI" iPhone PNGs to standard PNGs |

AppSync Unified (bundled in `assets/appsync/`) is by Karen/あけみ and Linus Yang, GPLv3, unmodified from
[akemin-dayo/AppSync](https://github.com/akemin-dayo/AppSync); see `assets/appsync/NOTICE.txt`.

The protocol details come from the excellent [libimobiledevice](https://libimobiledevice.org) project's
documentation and source. No code was copied.

## Device support

| Feature | Needs |
|---|---|
| Apps (.ipa) | iOS 8 or older (Apple removed app extraction in iOS 9); jailbroken devices with AFC2 on any version |
| Restore (install .ipa) | Any iOS version the app supports; purchased apps need their Apple ID signed in, or AppSync |
| App data, Music, Synced Videos, Other Audio, Photos, Voice Memos, Books | Any iOS version, no jailbreak |
| Contacts, Notes, Bookmarks, Calendars, Messages | Jailbreak with AFC2 ("Apple File Conduit 2" from Cydia) |
| Files | Media folder without a jailbreak; whole filesystem with AFC2 |

Tested on an iPod Touch 4th gen, iOS 6.1.6. The source has notes at each layer on what was learned along the way.

## What's been tested

On an iPod Touch 4th gen, iOS 6.1.6, jailbroken (AFC2). Other devices and iOS versions are untested.

✅ works · ⚠️ works with a limitation · ❌ doesn't work · — not tested yet

| Feature | Status | Notes |
|---|---|---|
| Back up apps (.ipa) | ✅ | All 52 apps; reruns skip saved ones |
| App data backup | ✅ | |
| Restore: install .ipa, with or without data | ✅ | |
| Restore: app data only | ✅ | |
| Uninstall | ✅ | |
| Auto-backup on plug-in | ✅ | |
| Music: browse and save songs | ✅ | |
| Playlists (.m3u) | ✅ | |
| Photos & videos | ✅ | |
| Voice Memos | ✅ | |
| Books: save | ✅ | EPUB and PDF, including books added in iBooks itself |
| Books: add over USB | ✅ | EPUB and PDF. PDFs are in iBooks' PDFs collection |
| Books: add over Wi-Fi | ✅ | For a PDF, tap the page to show "Open in iBooks" |
| Podcasts | ✅ | |
| Synced videos, audiobooks, iTunes U, ringtones | — | None on the test device |
| Adding songs | ✅ | Through the device's own sync service, so it writes the library entries itself; 69 MP3s with covers in one go |
| Adding videos or other audio | — | Not built yet |
| Orphaned Songs (find and delete unlisted song files) | ✅ | |
| Contacts, Notes, Bookmarks, Calendars | ✅ | |
| Messages | ✅ | |
| Safari and call history | ✅ | |
| Cydia packages | ✅ | |
| Device info | ⚠️ | Battery cycle count and capacity aren't reported by iOS 6, so health shows as unknown |
| Power: restart, shut down, sleep | ✅ | |
| Home screen: save and restore layout | ✅ | |
| Home screen: save wallpapers | ✅ | WinterBoard theme wallpapers untested (no active theme) |
| System log | ✅ | |
| Crash reports | ✅ | |
| Full backup | ✅ | 330 MB in under a minute; later runs copy only changes, or start fresh |
| Files: browse and save (AFC2, whole filesystem) | ✅ | |
| Files: upload, rename, copy, move, delete | ✅ | |
| Music library: back up and restore | ✅ | With and without artwork |
| Album art: back up only | ✅ | |
| Album art: restore only | ✅ | 10,814 files; the current artwork can be backed up first |
| Album art: compress covers to 75 KB | ✅ | 2,995 covers, 432.5 MB → 199.7 MB; covers still show in the album list and Now Playing |
| Album art: add or replace covers | ✅ | From a picked image (6 songs, after a backup with artwork) and from the covers inside the song files (13 songs); covers appear in Music as they arrive |
| Album art: find unused artwork | ✅ | 3,604 leftover covers (196.5 MB) deleted; every song kept its cover |
| Library › List | ✅ | Artist - Album - Song and Artist - Album, with and missing album art; .txt and .csv |
| Back Up Apps › Save a list | ✅ | Title - Version - Package Name and with Publisher (47 of 50 found), 50 apps |
| Clean up | ✅ | |
| Certificates over USB | ✅ | Fixes Safari's "certificate is invalid" error |
| Certificates over Wi-Fi | ✅ | Installed from Safari |
| Install Packages | ✅ | AppSync Unified and MobileTerminal 520-2 (bundled), and .debs from the phone |
| Moist Repo | ✅ | Add to and remove from Cydia |
| Save activity log | ✅ | |
| Stop button and progress | ✅ | |

## Building

Open in Android Studio, or run `./gradlew assembleDebug`. Unit tests: `./gradlew testDebugUnitTest`.
The TLS test needs `openssl` on your PATH.

Release builds are signed with a key from `keystore.properties` (local) or GitHub Actions secrets.
Pushing a tag like `v1.0` builds a signed APK and publishes it on the Releases page.

## License

MIT. See [LICENSE](LICENSE), which also includes the no-warranty terms.
