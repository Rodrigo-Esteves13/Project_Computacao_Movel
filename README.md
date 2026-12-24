# Farol

> Look before you click.

Android app (Kotlin + Jetpack Compose) for non-intrusive reconnaissance of domains and IPs. It uses public data only (DNS, RDAP, the .PT registry over WHOIS, InternetDB, a normal HTTPS request to the site). It does not do port scanning.

Current version: **1.2** (Android 8.0 or later). Signed APKs of releases are on the GitHub Releases page.

## Features
- A score from 0 to 100 for a domain or IPv4 address, with a sentence that says what it means and a plain explanation of each check: secure connection, browser protections, domain age, fake email protection, server exposure and reputation. A link shortener gets no number.
- **Your own score settings:** six weights that add up to 100%, three presets and four critical limits. Other limits are fixed (very recent domain, free hosting, one or two VirusTotal detections, redirect to HTTP, imitated name).
- **Ask before a link opens:** make Farol your default app for links (Settings > Links in other apps). When you tap a link in another app, Farol shows the real domain first: analyze it, open it in your browser, or cancel. Farol offers this once, on the first use.
- **Check a copied message:** copy a message, then tap the card on Home. You can also share text with Farol or pick "Open with Farol" in the text selection menu. If the text has several addresses, you choose one.
- History, favorites with an optional daily re-check, and "My network" for your public IP.
- Sounds and vibration, each with its own switch.

### New in 1.2
- A verdict sentence under the score, also in the shared report.
- New score limits that cannot be changed: 60 for a domain under 30 days old, a page on a free host, one or two malicious detections or a redirect to plain HTTP; 79 for a name that imitates a known one.
- Fixes in favorite alerts, the daily check, cleanup between accounts, links from other apps and error messages.
- Links tapped in other apps, and copied messages.
- Fewer false alarms: for a website, ports 22, 80, 443, 8080, 8443 and the other web ports Cloudflare keeps open are normal (only 80 and 443 in "My network"); missing security headers are at most a warning; a domain without mail servers and without SPF gets at least 10 of the 20 email points.
- Sounds and vibration rebuilt, with a "Try them" button.
- The Re-analyze button matches the cards.

## Requirements
- Android Studio **Quail 3 | 2026.1.3** (or newer, but the project is pinned to this version)
- JDK: Android Studio's **Embedded JDK (JBR)** (*Settings → Build Tools → Gradle → Gradle JDK*). The project does not require a specific JDK version. It was compiled with Java 25 for 1.2 and not verified with Java 21 (the CI is set to JDK 21)
- Versions pinned in `gradle/libs.versions.toml`: AGP 9.3.0, Gradle 9.5.0 (wrapper), Kotlin 2.4.10
- `minSdk` 26, `compileSdk`/`targetSdk` 36 (install the Android 36 platform in the SDK Manager)
- Needs internet access. No API keys are required to build or run; the reputation check needs your own VirusTotal key (see below).

## Running
1. `git clone` the repository
2. *File → Open* in Android Studio and wait for the Gradle sync
3. ▶ Run (recommended AVD: Pixel, x86_64 image with Google APIs, API 36) or a phone over USB cable

Unit tests (no emulator): `./gradlew :app:testDebugUnitTest`  
Firestore rules tests (Node 20+ and Java 21+; local emulator, no Firebase project touched): `cd firestore-tests`, `npm install`, `npm test`
Debug APK: `./gradlew :app:assembleDebug` (output in `app/build/outputs/apk/debug/`)

## Manual tests
| Input | Expected |
|---|---|
| `github.com` | High score; valid certificate; SPF + DMARC present |
| `expired.badssl.com` | Critical certificate (expired) |
| `self-signed.badssl.com` | Critical certificate (untrusted) |
| `wrong.host.badssl.com` | Critical certificate (name mismatch) |
| `https://www.GitHub.com/explore` | Normalized to `www.github.com` |
| `doesnotexist123abc.pt` | "Domain not found" |
| `8.8.8.8` | IP analysis: ports 53/443, owner via RDAP |
| `abc` | Validation error, no request made |
| Empty field | "Analyze" is disabled |
| Airplane mode | "No internet connection", no crash |
| Rotate the screen mid-analysis | Analysis continues |
| Same target twice within 10 min | Result comes from the cache |
| Copy a text with two links, then "Check a copied message" | Asks which address to analyze |
| Tap a link in another app, with Farol as the default for links | "Look before you click" with the real domain; nothing is contacted before an answer |

## Privacy and ethics
- Non-intrusive only (Portuguese Law no. 109/2009, art. 6): the app reads public data and sends ordinary requests to the site's home page. It does not scan ports or try to get in.
- Searched targets are sent to third parties: Google (DNS), Shodan (InternetDB), RDAP registries, DNS.PT (.pt domains only, over WHOIS, which is not encrypted), VirusTotal (only if you save your own key), the analyzed site itself, Shodan CVEDB (a CVE you open) and your device's DNS resolver. ipify sees your public IP in "My network". With an account, history, favorites and settings are kept in Firebase. The app has no server of its own.
- The clipboard is read only when you tap "Check a copied message". A link tapped in another app is not contacted until you answer.
- Accounts (email and password) are handled by Firebase Authentication in the United States; the account can be deleted in Settings.
- History, favorites and settings are stored per account in Cloud Firestore (EU region). Other users cannot read them (`firestore.rules`), but whoever manages the Firebase project can. They are removed when the account is deleted.
- A high score does not guarantee that a site is legitimate.

## Architecture
MVVM + Repository, manual dependency injection (`AppContainer`). Checks run in parallel; the score and evaluation logic lives in `domain/` (pure Kotlin, tested with JUnit).

## Firebase setup (accounts)
Sign-in needs a Firebase project: create it in the Firebase console, enable Authentication with the Email/Password provider, add an Android app with the id `pt.ismai.farol` and put the downloaded file at `app/google-services.json`. Then enable Cloud Firestore (production mode, an EU location) and publish the rules in `firestore.rules`. The file is ignored by git because it holds an API key: restrict that key in Google Cloud to the Android package `pt.ismai.farol` and the SHA-1 of your signing key (`./gradlew signingReport`); each machine or keystore needs its SHA-1 added. Without that file the app still builds and runs, but with no sign-in screen (no accounts).

## Release build
`./gradlew :app:assembleRelease` produces a minified (R8) and resource-shrunk APK. To sign it, create your own keystore and a file `keystore.properties` in the project root (both are ignored by git):

```
storeFile=farol-release.jks
storePassword=...
keyAlias=farol
keyPassword=...
```

Create the keystore with `keytool -genkeypair -v -keystore farol-release.jks -alias farol -keyalg RSA -keysize 2048 -validity 10000`. Without `keystore.properties` the release APK is built unsigned, which cannot be installed. If you use the Firebase login, add the release key's SHA-1 (`keytool -list -v -keystore farol-release.jks`) to the Android API key restriction in Google Cloud, or sign-in fails.

## VirusTotal (optional)
The reputation check asks VirusTotal whether its security engines flag a domain. No key ships with the app: each user can add their own. Create a free account at virustotal.com, copy the API key from your profile and save it in Farol under Settings > VirusTotal key (you need to be signed in). The key is stored with your account in Firestore, readable only by you and by whoever manages the Firebase project. Without a key the reputation check is unavailable.
