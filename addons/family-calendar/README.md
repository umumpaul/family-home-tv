# Family Calendar

The family's Google Calendar on the TV, trimmed to two things: the launcher's **Up next** panel (the next three
events above the dock, each with its time or day and its calendar's colour), and **Add a calendar** from a phone by
QR code — no calendar links typed on a remote.

It is a trimmed port of [foomoon's tv-family-calendar](https://github.com/foomoon/tv-family-calendar) (MIT): the
iCal engine, the QR onboarding and the read-only provider, without the week/month/day screens, weather, maps or
seasonal backgrounds. See `LICENSE-foomoon` for its licence.

## What it does

- **Calendars screen** (the app's launcher icon, or its Calendar card on Home): the list, add, turn one off,
  recolour, remove, and the **Up next on Home** switch.
- **Add a calendar:** the app shows a QR code; while that screen is open (and only then), the TV serves a small page
  on port 8765 that only answers with the one-time code shown on the TV. The phone pastes Google Calendar's
  *secret iCal address* (or any iCal link, `webcal://` included); the TV fetches it before keeping it, so the phone
  hears at once whether the link is a calendar. Nothing goes through the internet on the way.
- **Up next panel on Home:** with `calendar_panel` set to this app's package (`family.calendar`, in `config.xml` or
  a theme) and **Up next on Home** on here, the launcher shows the next three events above the dock. Home asks
  again each time it comes back and every five minutes; the panel steps aside as the cards scroll.

Calendars are fetched only when Home asks or the Calendars screen is open, at most every 15 minutes, and the last
good copy of each is kept, so the panel still shows the week offline. No account, no background service.

## Permissions

- `INTERNET`: your calendars' iCal links, and the Add calendar page a phone opens on your home network while its QR
  screen is open. Nothing else, and no telemetry.

## Install

Build and install over ADB like the launcher (JDK 17, Android SDK platform 34):

```sh
cd addons/family-calendar && ../gradlew assembleRelease        # or ./gradlew with the repo's toolchain
adb install -r app/build/outputs/apk/release/app-release.apk
```

Then point the launcher at it: put `"calendar_panel": "family.calendar"` in the launcher's `config.json` (or a
theme), and turn **Up next on Home** on in the app's Calendars screen.

For screenshots and testing without real calendars, demo mode shows the example family's week from
`assets/demo`: `adb shell am start -n family.calendar/.CalendarsActivity --ez demo true` (`--ez demo false` and an
app restart to leave it).

## Screenshots

![Add a calendar's QR code](screenshot.jpg)
