# Farol

> Look before you click.

Android app (Kotlin + Jetpack Compose) for non-intrusive reconnaissance of domains and IPs. It uses public data only (DNS, RDAP, the .PT registry over WHOIS, InternetDB, a normal HTTPS request to the site). It does not do port scanning.

Current version: **3.1.0** (Android 8.0 or later). Signed APKs of releases are on the GitHub Releases page.

## Features
- A score from 0 to 100 for a domain or IPv4 address (for an IPv4 address it rests only on the server exposure and is 60 at most), with a sentence that says what it means and a plain explanation of each check: secure connection, browser protections, domain age, fake email protection, server exposure and reputation. A link shortener gets no number.
- **Your own score settings:** six weights that add up to 100%, five profiles that set everything at once (recommended, everyday user, technical, strict, no limits), all the limits, the levels of Good and Warning and the rules of each check (days, points, normal ports, detections). The limits can also be switched off. The result then shows the score Farol's own settings would give, and Farol still asks before opening a site it considers critical.
- **Ask before a link opens:** make Farol your default app for links (Settings > Links in other apps). When you tap a link in another app, Farol shows the real domain first: analyze it, open it in your browser, or cancel. Farol offers this once, on the first use.
- **Trusted sites:** links to the sites you choose open at once in your main browser (Settings > Trusted sites, or the button under a result that is not critical). Only the site itself is trusted, unless you also accept the risk of its subdomains.
- **Check a copied message:** copy a message, then tap the card on Home. You can also share text with Farol or pick "Open with Farol" in the text selection menu. If the text has several addresses, you choose one.
- Works without an account. With one, Farol keeps your history (the last 500 analyses, and the last 20 of each address) and favorites with an optional daily re-check.
- "My network" for your public IP.
- Sounds and vibration, each with its own switch.

### New in 3.1.0
- The app itself works as in 3.0.0. This release is about checking it.
- The tests of the Firestore security rules now run in the CI, on every push to `main` and on every pull request.
- The score was measured on 120 real domains, without VirusTotal. Of the 54 phishing sites that got a score, 7 (13%) were rated Good, against 30 of the 50 popular and Portuguese sites (60%). The sample is small and the weights did not change. Anyone can repeat it with their own list (see `ScoreSampleTest` below).

### New in 3.0.0
- Firebase App Check, with Google Play Integrity in the release APK, checks that requests to the account data come from the genuine app. Once that protection is turned on, versions up to 2.1.1 (the last published) can no longer reach the account, so they must be updated. Without an account nothing changes.
- The history keeps the last 500 analyses and deletes the oldest, with or without an account. The latest analysis of each favorite always stays.
- The VirusTotal key has its own screen, opened from Settings. The field only appears when there is no key or when you choose to change it, and Farol says what happens before a key is changed or removed.
- Trusted sites come first in Settings, with how many there are.

### New in 2.1.1
- A critical result no longer offers to trust the site. Before, that button appeared right under "Do not open this address".

### New in 2.1.0
- Trusted sites. Each account has its own list, which follows it to other phones; without an account the list stays on the phone. The question comes back if a link carries the address of another site, or if the latest analysis found serious problems. Short links cannot be trusted.
- Before a trusted subdomain opens, Farol asks it, without the part after `?`, whether it redirects to another site. If it does, or if there is no answer in 5 seconds, you are asked. A page that redirects with JavaScript is not noticed.
- Main browser: the one Farol hands links over to, listed first in every question.

### New in 2.0
- An account is optional: the app opens on the home screen. Without one, the analyses are kept in memory and are gone when the app closes. They are not moved to an account.
- The link you came from is offered again under the result: go back without opening it, or open it in your browser. Farol asks again unless the result was good. After a critical result no browser is offered until you say you are sure, also when you tap a link to that site again.
- The history keeps the last 20 analyses of each address and deletes the older ones.
- The result shows first what matters to someone about to open a link. Headers, email protection, server exposure and DNS are folded under "Technical details"; possible known flaws in the server are always shown.
- A button in the result leads to the VirusTotal key when there is none.
- The app is in English and European Portuguese. It follows the phone, or the language chosen for Farol in Android 13 or later.
- Every number of the score can be changed: all the limits (or none at all), the levels of Good, Warning and Critical, and the days and points of each check. The recommended values stay the default.
- Fairer scores: a domain under a year is never Good (79 at most), a bare IP address gets 60 at most, and weak settings alone (headers, email, ports) no longer make a site on an old domain Critical.
- More Portuguese names are watched for imitation (`ctt-entrega.com`), and the question about a tapped link already warns about an imitated name, a short link, a free host or an IP address.
- A new account gets an email with a link that confirms the address. Nothing is blocked without it.
- A known name under an ending it does not use, like `paypal.top`, is reported as a possible imitation.
- On wide screens the tabs are beside the content. The icon follows the themed icons of Android 13, and each browser is offered with its icon.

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
- JDK: Android Studio's **Embedded JDK (JBR)** (*Settings → Build Tools → Gradle → Gradle JDK*). The project does not require a specific JDK version. It was compiled with Java 25 here and with JDK 21 in the CI
- Versions pinned in `gradle/libs.versions.toml`: AGP 9.3.0, Gradle 9.5.0 (wrapper), Kotlin 2.4.10
- `minSdk` 26, `compileSdk`/`targetSdk` 36 (install the Android 36 platform in the SDK Manager)
- Needs internet access. No API keys are required to build or run; the reputation check needs your own VirusTotal key (see below).

## Running
1. `git clone` the repository
2. *File → Open* in Android Studio and wait for the Gradle sync
3. ▶ Run (recommended AVD: Pixel, x86_64 image with Google APIs, API 36) or a phone over USB cable

Unit tests (no emulator): `./gradlew :app:testDebugUnitTest`  
Firestore rules tests (Node 24.12+ and Java 21+; local emulator, no Firebase project touched): `cd firestore-tests`, `npm install`, `npm test`  
Score on a sample of real domains (uses the internet, so it is skipped unless asked for): put one `group,domain` per line in a file, with the group `phishing` for the dangerous ones, set the environment variable `FAROL_SAMPLE` to its full path and run `./gradlew :app:testDebugUnitTest --tests "*ScoreSampleTest" --rerun`. The results are written next to the file. It takes about 4 minutes for 120 domains, because rdap.org allows 10 requests in 10 seconds. It contacts every site in the file, as the app does, and reads only the certificate and headers.  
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
| Trust `github.com` with its subdomains, then tap a link to `status.github.com` | Farol asks, because it redirects to `www.githubstatus.com` |

## Privacy and ethics
- Non-intrusive only (Portuguese Law no. 109/2009, art. 6): the app reads public data and sends ordinary requests to the site's home page. It does not scan ports or try to get in.
- Searched targets are sent to third parties: Google (DNS), Shodan (InternetDB), RDAP registries, DNS.PT (.pt domains only, over WHOIS, which is not encrypted), VirusTotal (only if you save your own key), the analyzed site itself, Shodan CVEDB (a CVE you open) and your device's DNS resolver. ipify sees your public IP in "My network". With an account, history, favorites, trusted sites and settings are kept in Firebase. The app has no server of its own.
- The clipboard is read only when you tap "Check a copied message". A link tapped in another app is not contacted until you answer, except a subdomain you chose to trust: it is asked whether it redirects.
- Accounts (email and password) are handled by Firebase Authentication in the United States; the account can be deleted in Settings.
- Without an account, the analyses stay in the memory of the phone. With one, history, favorites and settings are stored per account in Cloud Firestore (EU region). Other users cannot read them (`firestore.rules`), but whoever manages the Firebase project can. They are removed when the account is deleted.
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
