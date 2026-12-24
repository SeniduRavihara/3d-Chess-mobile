# 3D Chess

A complete chess game with a 3D board, in two versions that share `assets/chess_board.glb`:

| Folder | What it is |
| --- | --- |
| `kotlin-app/` | Native Android app (Kotlin, Jetpack Compose, OpenGL ES 3) |
| `App.tsx`, `components/` | React Native app (Expo, three.js) |

Both have full chess rules, a computer opponent with three levels, two-player mode, undo, and 2D and 3D boards.
The Kotlin app also saves the game in progress.

## Get the Kotlin APK from GitHub

Every push to `master` that touches the Kotlin app runs **Actions → Android APK**. Open the run and download
`3d-chess-apk`. To publish a release with the APK attached, push a tag such as `v1.0.0`.

The APK is signed with the test key in `kotlin-app/app/debug.keystore`, which is fine for installing it yourself.
Use your own private key before publishing to a store.

## Build locally

```sh
cd kotlin-app
./gradlew :engine:test           # chess rules and computer player
./gradlew :app:assembleRelease   # needs the Android SDK
```

React Native: `npm ci`, then `npm run android`.

## Credit

3D model: ["Chess Board"](https://sketchfab.com/3d-models/chess-board-a0fb4aa0e75649e0991a2571ab70ea44) by
[Anthony Yanez](https://sketchfab.com/paulyanez), licensed under [CC BY 4.0](http://creativecommons.org/licenses/by/4.0/).
The app adjusts the materials and moves the pieces.
