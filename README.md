# Purple Wave Bidder: take-home exercise

Purple Wave runs online auctions for used equipment: tractors, trucks, construction machinery. We're building an Android app for bidders. You're getting an early version: a Kotlin and Jetpack Compose app that shows one auction item and lets you bid on it, plus a mock server that can simulate a weak cellular connection in an auction's closing seconds.

## The request from product

> Bidders are telling us three things. Some bids vanish. Some bids show up twice. And some bidders who turned off our promotional notifications stopped getting "You've been outbid" alerts too. Fix what matters most.
>
> Also: maximum (proxy) bids are coming next month. A bidder will set the most they're willing to pay, and we'll bid for them up to that amount.

## Ground rules

- **Spend no more than 3 hours.** You won't finish everything, and that's intentional. We're interested in what you choose to do and why.
- **Use AI.** Claude Code is preferred, but any tool is fine. We expect you to use it, and we'll look at how you did.
- **Nobody is available for questions.** Where something is unclear, decide, and write down the assumption. The one exception: if you can't get the project to build or run, reply to the email that sent you this exercise and we'll sort it out without counting the time.
- You can add libraries. The app must still build with `./gradlew assembleDebug` and run on an emulator against the mock server.

## Getting started

On GitHub, click **Use this template → Create a new repository** and set it to **Private**. Please don't fork: forks of this repo are public, so other candidates could see your work. Clone your new repository and work there.

## What to send back

1. **Your repository, committed as you go.** Please don't squash; we want to see how the work progressed.
2. **`DECISIONS.md`** in the repo root, covering:
   - the assumptions you made
   - what you prioritized and why
   - what you considered and rejected
   - what you'd do next with more time
   - anything you think is wrong in the codebase but chose not to touch
3. **Your AI session transcripts or prompt history** (for Claude Code, export or copy the session; for other tools, whatever they let you save). Put them in a `transcripts/` folder.
4. **Tests for the code you wrote.** `./gradlew test` should pass.

Return it within 3 business days by adding `mimmell` as a collaborator on your private repository (Settings → Collaborators), then replying to the email that sent you this exercise. If you can't use GitHub, a zip that includes the `.git` folder works too.

After you submit, we'll have a session to walk through your work and make a change to it together.

## Running it

Requires JDK 17+, the Android SDK (Android Studio installs it), an emulator running Android 8.0 or newer (Android 13+ recommended, for the notification permission), and Node 20+ for the mock server.

```bash
node server/index.js            # terminal 1: mock API on port 4000
./gradlew installDebug          # terminal 2: build and install on the running emulator
```

Or open the project in Android Studio and press Run. The emulator reaches your computer at `10.0.2.2`, which is the default.

On a physical phone over USB, forward the port and point the app at it:

```bash
adb reverse tcp:4000 tcp:4000
./gradlew installDebug -PapiBaseUrl=http://localhost:4000/
```

```bash
./gradlew test                  # unit tests
```

There's no login screen: the app signs in as a demo bidder (`bidder_1001`). A simulated competitor (`bidder_2002`) bids against you every so often.

## Simulating a bad connection

The mock server can behave like a phone on a weak cell signal. Pick a profile:

```bash
node server/index.js                      # good connection
node server/index.js --profile=cellular   # patchy signal
node server/index.js --profile=closing    # weak signal in a busy auction's final minutes
```

| Profile | Latency | Bid fails, nothing saved | Bid saved, response lost | Live connection dropped | Competitor bids | Access token lasts | Auction closes in |
|---|---|---|---|---|---|---|---|
| `good` | 150 ms | 0% | 0% | never | every ~20 s | 10 min | 30 min |
| `cellular` | 1.2 s | 10% | 20% | every 40 s | every ~12 s | 2 min | 15 min |
| `closing` | 2.5 s | 15% | 35% | every 20 s | every ~6 s | 45 s | 6 min |

The network problems only affect placing bids and the live connection. Everything else (signing in, loading the item, the inspection endpoints) always works.

You can also set values directly: `--latency-ms=500 --fail-rate=0.1 --drop-response-rate=0.1 --socket-drop-sec=30 --competitor-every-sec=10 --token-ttl-sec=60 --closes-in-sec=300 --port=4000`.

The server logs every request and what happened to it. To see what it has actually received, open `http://localhost:4000/bids`. To start the auction over, `curl -X POST http://localhost:4000/admin/reset`.

The API is documented in [`docs/API.md`](docs/API.md).

## Project layout

```
app/src/main/java/com/purplewave/bidder/
  data/            API client, auth, bid repository, models
  live/            live price feed (WebSocket)
  notifications/   notification channels and alerts
  ui/              item screen and its ViewModel
  AppContainer.kt  wiring (no DI framework)
app/src/test/      unit tests
server/            mock bid API (Node, no dependencies)
docs/API.md        API reference
```
