# Time Travel for Drivers

An Android app that shows how much time a different speed gives you on the trip you drive now.

You enter a destination. The app measures the distance that remains on the route and shows five lines:

```
 130    -4 min    19 min
 120    -2 min    21 min
 110 NOW  23 min
 100    +2 min    25 min
  90    +5 min    28 min
```

The large value on each line is the time that the other speed saves or costs.

The idea is the paceometer (Peer and Gamliel, 2013), made popular by Rory Sutherland: a dial that shows the minutes for a fixed distance. The app is a companion to Waze. It is not a navigation app.

## Functions in version 0.2.0

- Destination from a search, from "Share" in a map app, or from a `geo:` link.
- Dial with the speed in km/h and the minutes for 10 km.
- Five duration lines. The speed base is the average of the last 40 seconds.
- A line shows `--` when its speed is below 5 km/h.
- The remaining distance is measured along the route line. The app gets a new route when you leave the route.
- "Open in Waze" starts Waze with the destination.
- "Float" shows the five lines in a small window on top of other apps. Drag it to move it. Tap it two times to open the app.
- Split screen is supported.
- Recent destinations and a trip history, saved on the phone. You can delete each item.
- Trip summary at the end: time, distance, average speed, and the time the same distance takes at 10 or 20 km/h more or less.

Not tested on a phone yet. See `CHANGELOG.md`.

## Parts

| Folder | Content |
| --- | --- |
| `app/` | Android app. Kotlin, platform APIs only. No androidx, no Google Play Services. |
| `app/.../core/` | The calculations. Plain Kotlin with unit tests. |
| `server/` | Proxy between the app and the Google Maps Platform. Node 20, no dependencies. |

The app talks only to the proxy. The Google key stays on the server.

## Build the app

You need the Android SDK (platform 35, build tools 35.0.1), JDK 17 and Gradle 8.11.

```bash
gradle :app:testDebugUnitTest :app:assembleDebug -PbackendUrl=https://your.server
```

`build.sh` does the same in a container on an arm64 Linux host, where the Google build tools do not run directly.

The server address can also be set in the app: Settings on the first screen.

## Run the server

```bash
cd server && cp .env.example .env
```

Put a Google Maps Platform key in `.env`. The key needs the Places API (New) and the Routes API.

```bash
cd server && node --env-file=.env server.mjs
```

Put the server behind a reverse proxy with TLS. The server limits each client address to 30 requests in a minute and stops all Google calls after `DAILY_CAP` calls in a day.

| Endpoint | Answer |
| --- | --- |
| `GET /v1/search?q=TEXT&lat=..&lon=..` | `{ results: [{ name, address, lat, lon }] }` |
| `GET /v1/route?from=LAT,LON&to=LAT,LON` | `{ distanceMeters, durationSeconds, polyline }` |
| `GET /v1/resolve?text=SHARED_TEXT` | `{ name, address, lat, lon }` |

Tests: `cd server && node --test`.

## Privacy

The app sends your position to the server only to get a route and to sort search results. The server stores nothing. It sends the request to Google.

## Licence

GPL-3.0-or-later. See `LICENSE`.

The app includes the Rubik font, under the SIL Open Font License. See `OFL-Rubik.txt`.
