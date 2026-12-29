# MyVibe

A small offline music and video player for Android. No ads and no internet permission.

## Features
- Plays the songs on the phone, also with the screen off
- Notification buttons: 5 sec back, previous, play/pause, next, 5 sec forward
- Videos by folder or all together, in list or grid view
- Video gestures: brightness, volume, seek, double tap 5 sec, hold for 2x speed
- Background play switch for videos
- Change the app title, rename songs and videos

## Build
Needs the Android SDK (build tools 35, platform 35) and a JDK 17.

    ./build.sh

The first build creates a signing key in `key/`. Keep that folder safe and never commit it:
without it the installed app cannot be updated.
