# Tushu Music

A small **offline music and video player for Android**, written in plain Java.
No ads, no account, no internet permission, and no libraries. The APK is about 125 KB.

## Screenshots
Made with sample songs and videos.

| Songs | Music player | Video folders | Video list | Video player |
|---|---|---|---|---|
| <img src="screenshots/songs.png" width="180" alt="Songs screen"> | <img src="screenshots/music.png" width="180" alt="Music player"> | <img src="screenshots/folders.png" width="180" alt="Video folders"> | <img src="screenshots/videos.png" width="180" alt="Video list"> | <img src="screenshots/player.png" width="180" alt="Video player"> |

## Features

**Music**
- Plays the songs on your phone, also with the screen off
- Notification buttons: 5 seconds back, previous, play/pause, next, 5 seconds forward
- Play modes: in order, repeat all, repeat one, random (Back returns to the songs you really heard)
- Search by song or artist, sort the list

**Video**
- Browse by folder or all videos together, in list or grid view
- Swipe for brightness, volume and seeking
- Double tap the sides to jump 5 seconds, hold for 2x speed
- Speed, loop, screen lock, fit/crop/stretch, rotate, full screen
- Background play switch: keep the sound when you leave the app or lock the phone
- Resumes a video where you stopped
- Pop-up (picture-in-picture) window
- Subtitles from an `.srt` or `.vtt` file, remembered for each video

**Swipes** (finger direction)
- Song list: right to left opens Videos; on Videos, left to right goes back to Songs
- Current song screen: right to left for the next song, left to right for the previous one

**Names**
- Tap the title to give the app your own name
- Long press a song or video to rename it

## Download
Get [TushuMusic-4.8.apk](apk/TushuMusic-4.8.apk) from the `apk` folder, or from the [latest release](../../releases/latest). Your phone may ask you to allow installing from this source.

## Requirements
Android 8.0 (API 26) or newer.

## Permissions
| Permission | Why |
|---|---|
| Music, videos / storage | To list and play your files |
| Foreground service, wake lock | To keep playing with the screen off |

## Build
You need the Android SDK (platform 35, build tools 35.0.0), a JDK 17, `zip` and `bash`.

```bash
export ANDROID_SDK=/path/to/android-sdk
export JDK=/path/to/jdk17
./build.sh              # makes TushuMusic.apk
./build.sh "My Music"   # same app, another name under the icon
adb install -r TushuMusic.apk
```

The first build creates your own signing key in `key/`. **Keep that folder safe and never commit it:**
without it an installed app cannot be updated.

## Project layout
```
src/my/simple/music/   app code
res/                   layouts, icons and animations
test/                  play order tests (run on a PC)
build.sh               build script, no Gradle
```
