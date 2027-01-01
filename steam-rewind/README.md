# Steam Rewind for Mac

[Project page](https://prismet.xyz/work/steam-rewind.html) · [Browser edition](https://prismet.xyz/steam)

Open `SteamRewind.xcodeproj` in Xcode on macOS 14 or later and run the SteamRewind scheme. The demo uses a built-in game library. For live requests, set `STEAM_WEB_API_KEY` locally. A key entered through Settings is saved in a local JSON file under Application Support. Keep that file out of version control.

The [SteamKit](SteamKit) package contains a separate model and a fictional test profile. Run `swift test --package-path SteamKit` to check decoding and playtime calculations.
