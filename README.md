<a id="english"></a>

# rePod

**English** · [Deutsch](#deutsch) · [![PayPal: Support](https://img.shields.io/badge/PayPal-Support-f0b44c?logo=paypal&logoColor=white&labelColor=17130f)](https://www.paypal.com/donate/?hosted_button_id=WR5F83VBGN8R2)

**Your old smartphone. Your new music player.**

rePod turns unused Android smartphones into dedicated, distraction-free audio players, like the MP3 players of the old days.

Instead of buying new hardware, rePod gives existing devices a second life. It combines a minimal interface, your own audio library, local music playback and a dedicated kiosk mode. Optionally, rePod can also play approved playlists and albums from your own Spotify Premium account.

No social media. No notifications. No distractions. Just your audio.

*Reuse. Rediscover. Retro. Listen.*

> **Test version 0.22.0-preview.** Setting it up erases the device.
> Please only try it on a device whose data you no longer need.

## How it works

After setup, the phone starts directly in rePod. Other apps, the home screen, the app overview and notifications stay out of the way.
Options and leaving rePod are protected by the Android screen lock (PIN, pattern or password), so nothing pulls you out of your music by accident.

## QR code setup

![rePod setup code](setup/repod-qr.png)

## What you need

- An Android device with **Android 7.1.1 or newer**.
  Android 7.0 is not supported: it does not trust the certificate of GitHub's download server, so the download during setup fails.
  Android 5 and 6 have no QR setup at all.
- Wi-Fi during setup.
- This QR code on a second screen or printed out.

## Setup

1. **Factory reset the device.** This erases all data.
   Remove any signed-in Google accounts first, so the device does not ask for the old account after the reset.
2. On the **welcome screen, tap the same spot six times.** A QR scanner opens.
   Depending on the Android version, the device may ask for Wi-Fi first. On Android 7 and 8 it then downloads a QR scanner first.
3. **Scan the QR code above.**
4. Connect to Wi-Fi and accept the device management notices. Android downloads and sets up rePod.
   Android always says that an organization manages the device. With rePod that organization is **rePod itself** on this device: there is no employer or school, and nothing is sent anywhere. Android requires these notices and they cannot be hidden.
5. When rePod asks: **set a screen lock** (PIN, pattern or password). It protects Options and leaving rePod.
6. Done: rePod now runs in kiosk mode.

The QR code contains no Wi-Fi credentials and no personal data, only the download link and the app's signature check (see [`setup/provisioning.json`](setup/provisioning.json)).

## Using rePod

- **Navigation:** A tap on the rePod logo at the top always leads back to the start of the library. Inside a category, the line with the arrow goes up one level.
- **Options:** Press and hold the rePod logo at the top, then confirm with the screen lock. There you can:
  - *Options over Wi-Fi:* on a computer in the same Wi-Fi, open **http://repod.local:8080** (if that does not work, the numeric address shown below it) and enter the code. There you can upload MP3 files or whole folders (each folder becomes an album), approve albums and sort them into categories, manage categories and covers, set up Spotify, set the maximum volume and save or restore a backup of all of this. It keeps running while you use rePod, also with the screen off, and ends after 15 minutes without activity in the browser. A Wi-Fi symbol at the top shows that it is on; tap it to end it early.
  - *Manage library:* approve albums and sort them into categories. Tap a cover to pick one of 50 built-in covers (or your uploaded image).
  - *Categories:* create your own categories, also nested, such as Audiobooks › Detectives. In the library they appear as tiles before the albums; everything without a category is listed below them. Each category sorts its albums by name or by release date (oldest or newest first; the date comes from Spotify albums).
  - *Spotify:* see below.
  - *Check for updates:* installs a newer rePod from this page without a reset. rePod restarts by itself in kiosk mode.
  - Maximum volume. The volume buttons change the volume in normal steps, never above this maximum.
  - *Leave:* opens normal Android, for example for Wi-Fi settings. Open rePod again to restart the kiosk.

rePod starts with an empty library; there is no demo content. The interface follows the system language: German on German devices, English everywhere else.

Devices set up before version 0.19 (from the former repod-releases page) look for updates at the old address. Set them up once more with the QR code above; save your categories first with the backup on the Wi-Fi page if your version has it.

## Spotify (optional)

Optional. Your own MP3s work without it. rePod then plays playlists and albums that you approve from your own Spotify account, through the Spotify app on the device.

rePod contains no Spotify access key. Everyone registers their own free Spotify developer app once and enters its Client ID in rePod. Spotify offers these developer apps to individuals for personal use.

### What you need

- **Spotify Premium.** Spotify only allows playback control by other apps with Premium.
- The **Spotify app** installed and signed in on the rePod device.
- A computer with a browser for the Spotify developer dashboard.

### 1. Install the Spotify app on the rePod device

1. In rePod: press and hold the logo → confirm with the screen lock → **Leave**.
2. Open the Play Store and sign in with a Google account.
   Android calls it a **work account** there because rePod manages the device. That is normal: your account stays private and rePod sees none of it.
   Children's accounts with Google Family Link cannot be added on a managed device. Use a parent's account.
3. Install Spotify, open it and sign in. Then open rePod again.

### 2. Create your Spotify developer app

1. On a computer, open **https://developer.spotify.com/dashboard**, sign in with your Spotify account and accept Spotify's developer terms.
2. **Create app**:
   - App name and description: anything, for example "rePod".
   - **Redirect URI:** `repod://callback` (click *Add*).
   - Under *Which API/SDKs are you planning to use?* tick **Android** and **Web API**.
   - Save.
3. Open the app → **Settings → Edit** → *Android packages*:
   - Package name: `org.repod.app`
   - SHA1 fingerprint: `0E:87:76:0B:3E:D0:20:AB:B1:B0:31:60:A1:A2:E8:F0:32:D7:F3:53`
   - Click **Add** next to the package, then **Save** at the bottom.
4. Copy the **Client ID**. rePod never needs the *Client secret*, so do not share it.
5. If the Spotify account on the rePod device is not the one that owns the developer app: under **User Management**, add that account's name and email. A developer app can be used by up to 5 Spotify accounts.

rePod also shows these values under *Options → Spotify*.

### 3. Connect in rePod

1. *Options → Spotify* → paste the Client ID → **Save**.
2. **Connect to Spotify** → confirm in the Spotify window that opens.
   For security, the options close afterwards. Open them again.
3. *Options → Spotify*: switch on the playlists and albums that may be played and pick their category.
   Spotify does not share playlist folders with other apps, so rePod categories take their place.
4. Approved items appear in the library next to your own albums, marked with the Spotify icon. Tap one to see its tracks and start any of them. Spotify lists the tracks of albums and of playlists you created yourself; other playlists play as a whole.

**Privacy:** rePod stores only on the device: your Client ID, Spotify's sign-in key from the connection step, the approved items and their categories. Names and covers are loaded from Spotify when needed and are not saved. For this, rePod connects only to Spotify. *Disconnect Spotify* deletes everything immediately.

**If it does not work:**

- The Spotify window flickers and closes at once: check the package name and SHA1 fingerprint in the dashboard (*Add*, then *Save*), wait a few minutes and try again.
- "Spotify has not allowed rePod yet": tap *Connect to Spotify* again and confirm.
- Not all content plays: the account needs Spotify Premium.

Spotify is a trademark of Spotify AB. rePod is not affiliated with or endorsed by Spotify.

## Removing rePod

- **Without data loss:** *Options → Remove kiosk setup*. rePod gives up device management and can then be uninstalled normally in Android.
- **Alternatively:** Factory reset the device.

## Troubleshooting

- No QR scanner after tapping six times: the device is not freshly reset, or the manufacturer does not support this setup method.
- Download or checksum error: please report it with the device model and Android version.

## Checksums

- Signing certificate (SHA-256): `aeb0b9a93c922c39fa4334f169fd8ef30ee0b4ba1f395ba79b402bdd64efcf2b`
- The APK's SHA-256 checksum is listed with each version under *Releases*.

## Support rePod

rePod is free, with no ads, no tracking and no paid features. If you like it, your support helps me keep working on it. Thank you!

[![PayPal: Support](https://img.shields.io/badge/PayPal-Support-f0b44c?style=for-the-badge&logo=paypal&logoColor=white&labelColor=17130f)](https://www.paypal.com/donate/?hosted_button_id=WR5F83VBGN8R2)

<a id="source-code-and-licence"></a>

## Source code and licence

This repository contains rePod's source code; [BUILD.md](BUILD.md) explains how it works and how to build it. rePod is open source under the [GNU General Public License v3.0](LICENSE), Copyright © 2026 Matthias Fox. You may use, study, share and modify it; anyone who distributes a modified version must publish its source code under the same licence.

**Name and logo.** As an additional term under section 7(e) of the GPL, the name "rePod" and the rePod logo are not licensed: modified versions must use a different name and logo and must not suggest that they come from this project. Official, signed releases come only from this repository.

Third-party parts keep their own licences: the Spotify Android SDK (Apache 2.0) and the VT323 font (SIL Open Font License), see `app/src/main/assets/licenses`, plus the AndroidX/Media3 libraries fetched by Gradle (Apache 2.0).

**Contributions.** Pull requests are not accepted for now. Ideas and bug reports are welcome as issues.

---

<a id="deutsch"></a>

# rePod

[English](#english) · **Deutsch** · [![PayPal: Unterstützen](https://img.shields.io/badge/PayPal-Unterst%C3%BCtzen-f0b44c?logo=paypal&logoColor=white&labelColor=17130f)](https://www.paypal.com/donate/?hosted_button_id=WR5F83VBGN8R2)

**Dein altes Smartphone. Dein neuer Musikplayer.**

rePod macht aus ungenutzten Android-Smartphones eigenständige, ablenkungsfreie Musikplayer, wie die MP3-Player von früher.

Statt neue Hardware zu kaufen, gibt rePod vorhandenen Geräten ein zweites Leben. Es verbindet eine schlichte Oberfläche, deine eigene Audiobibliothek, lokale Musikwiedergabe und einen festen Kiosk-Modus. Auf Wunsch kann rePod zusätzlich freigegebene Playlists und Alben aus deinem eigenen Spotify-Premium-Konto abspielen.

Kein Social Media. Keine Benachrichtigungen. Keine Ablenkung. Nur deine Musik.

*Wiederverwenden. Wiederentdecken. Retro. Zuhören.*

> **Testversion 0.22.0-preview.** Bei der Einrichtung wird das Gerät gelöscht.
> Bitte nur auf einem Gerät ausprobieren, dessen Daten du nicht mehr brauchst.

## So funktioniert es

Nach der Einrichtung startet das Handy direkt in rePod. Andere Apps, Startbildschirm, App-Übersicht und Benachrichtigungen bleiben außen vor.
Optionen und Verlassen sind mit der Android-Gerätesperre (PIN, Muster oder Passwort) geschützt, damit dich nichts versehentlich aus der Musik holt.

## Einrichtung per QR-Code

![rePod-Einrichtungscode](setup/repod-qr.png)

## Was du brauchst

- Ein Android-Gerät mit **Android 7.1.1 oder neuer**.
  Android 7.0 geht nicht: Es kennt das Zertifikat des GitHub-Downloadservers nicht, daher schlägt der Download bei der Einrichtung fehl.
  Android 5 und 6 haben gar keine Einrichtung per QR-Code.
- WLAN während der Einrichtung.
- Den QR-Code oben auf einem zweiten Bildschirm oder ausgedruckt.

## Einrichtung

1. **Gerät auf Werkseinstellungen zurücksetzen.** Dabei werden alle Daten gelöscht.
   Vorher eventuell angemeldete Google-Konten entfernen, damit das Gerät nach dem Zurücksetzen nicht nach dem alten Konto fragt.
2. Auf dem **Willkommensbildschirm sechsmal auf dieselbe Stelle tippen.** Es öffnet sich ein QR-Scanner.
   Je nach Android-Version fragt das Gerät vorher nach dem WLAN. Unter Android 7 und 8 lädt es danach zuerst einen QR-Scanner herunter.
3. **Den QR-Code oben scannen.**
4. Mit dem WLAN verbinden und den Hinweisen zur Geräteverwaltung zustimmen. Android lädt rePod herunter und richtet es ein.
   Android spricht dabei immer von einer Organisation, die das Gerät verwaltet. Bei rePod ist diese Organisation **rePod selbst** auf diesem Gerät: Es gibt keinen Arbeitgeber und keine Schule, und es wird nichts irgendwohin übertragen. Android schreibt diese Hinweise vor, sie lassen sich nicht ausblenden.
5. Wenn rePod danach fragt: eine **Gerätesperre festlegen** (PIN, Muster oder Passwort). Diese schützt Optionen und Verlassen.
6. Fertig: rePod läuft jetzt im Kiosk-Modus.

Der QR-Code enthält keine WLAN-Zugangsdaten und keine persönlichen Daten, nur den Download-Link und die Signaturprüfung der App (siehe [`setup/provisioning.json`](setup/provisioning.json)).

## Bedienung

- **Navigation:** Ein Tipp auf das rePod-Logo oben führt immer zurück zum Anfang der Bibliothek. In einer Kategorie geht die Zeile mit dem Pfeil eine Ebene zurück.
- **Optionen:** Oben lange auf das rePod-Logo drücken und mit der Gerätesperre bestätigen. Dort kannst du:
  - *Optionen per WLAN:* An einem Computer im selben WLAN **http://repod.local:8080** öffnen (falls das nicht klappt, die darunter angezeigte Zahlenadresse) und den Code eingeben. Dort kannst du MP3-Dateien oder ganze Ordner hochladen (jeder Ordner wird ein Album), Alben freigeben und in Kategorien sortieren, Kategorien und Cover verwalten, Spotify einrichten, die Maximallautstärke einstellen und das alles als Backup sichern oder wiederherstellen. Es läuft weiter, während du rePod benutzt, auch bei ausgeschaltetem Bildschirm, und endet nach 15 Minuten ohne Aktivität im Browser. Ein WLAN-Symbol oben zeigt, dass es an ist; ein Tipp darauf beendet es vorzeitig.
  - *Bibliothek verwalten:* Alben freigeben und Kategorien zuordnen. Auf ein Cover tippen, um eines von 50 mitgelieferten Covern (oder dein hochgeladenes Bild) zu wählen.
  - *Kategorien:* Eigene Kategorien anlegen, auch verschachtelt, etwa Hörbücher › Detektive. In der Bibliothek erscheinen sie als Kacheln vor den Alben; alles ohne Kategorie steht darunter. Jede Kategorie sortiert ihre Alben nach Name oder nach Erscheinungsdatum (älteste oder neueste zuerst; das Datum kommt von Spotify-Alben).
  - *Spotify:* siehe unten.
  - *Nach Update suchen:* Installiert eine neuere rePod-Version von dieser Seite, ohne Zurücksetzen. rePod startet danach von selbst wieder im Kiosk-Modus.
  - Die maximale Lautstärke einstellen. Die Lautstärketasten ändern die Lautstärke in normalen Stufen, nie über diese Grenze.
  - *Verlassen:* Öffnet das normale Android, zum Beispiel für WLAN-Einstellungen. rePod erneut öffnen, um den Kiosk wieder zu starten.

rePod startet mit einer leeren Bibliothek, es gibt keine Demo-Inhalte. Die Oberfläche folgt der Systemsprache: Deutsch auf deutschen Geräten, sonst Englisch.

Geräte, die vor Version 0.19 eingerichtet wurden (über die frühere Seite repod-releases), suchen Updates noch an der alten Adresse. Richte sie einmalig mit dem QR-Code oben neu ein; sichere vorher deine Kategorien mit dem Backup auf der WLAN-Seite, falls deine Version es schon hat.

## Spotify (optional)

Optional. Deine eigenen MP3s funktionieren auch ohne. rePod spielt dann Playlists und Alben, die du aus deinem eigenen Spotify-Konto freigibst, über die Spotify-App auf dem Gerät ab.

rePod enthält keinen Spotify-Zugangsschlüssel. Jede und jeder legt einmalig eine eigene, kostenlose Spotify-Entwickler-App an und trägt deren Client-ID in rePod ein. Spotify bietet diese Entwickler-Apps Privatpersonen für den persönlichen Gebrauch an.

### Was du brauchst

- **Spotify Premium.** Spotify erlaubt die Steuerung durch andere Apps nur mit Premium.
- Die **Spotify-App**, installiert und angemeldet auf dem rePod-Gerät.
- Einen Computer mit Browser für das Spotify-Developer-Dashboard.

### 1. Spotify-App auf dem rePod-Gerät installieren

1. In rePod lange auf das Logo drücken → mit der Gerätesperre bestätigen → **Verlassen**.
2. Play Store öffnen und mit einem Google-Konto anmelden.
   Android nennt es dort **Arbeitskonto**, weil rePod das Gerät verwaltet. Das ist normal: Dein Konto bleibt privat, rePod sieht nichts davon.
   Kinderkonten mit Google Family Link lassen sich auf einem verwalteten Gerät nicht hinzufügen. Nimm das Konto eines Elternteils.
3. Spotify installieren, öffnen und anmelden. Danach rePod wieder öffnen.

### 2. Eigene Spotify-Entwickler-App anlegen

1. Am Computer **https://developer.spotify.com/dashboard** öffnen, mit deinem Spotify-Konto anmelden und die Entwicklerbedingungen von Spotify akzeptieren.
2. **Create app**:
   - App-Name und Beschreibung: beliebig, zum Beispiel „rePod“.
   - **Redirect URI:** `repod://callback` (auf *Add* klicken).
   - Unter *Which API/SDKs are you planning to use?* **Android** und **Web API** anhaken.
   - Speichern.
3. Die App öffnen → **Settings → Edit** → *Android packages*:
   - Package name: `org.repod.app`
   - SHA1 fingerprint: `0E:87:76:0B:3E:D0:20:AB:B1:B0:31:60:A1:A2:E8:F0:32:D7:F3:53`
   - Neben dem Paket auf **Add** klicken, danach unten auf **Save**.
4. Die **Client ID** kopieren. Das *Client secret* braucht rePod nie, gib es nicht weiter.
5. Falls auf dem rePod-Gerät ein anderes Spotify-Konto angemeldet ist als das, dem die Entwickler-App gehört: Unter **User Management** Name und E-Mail dieses Kontos eintragen. Eine Entwickler-App können bis zu 5 Spotify-Konten nutzen.

Diese Werte zeigt rePod auch unter *Optionen → Spotify* an.

### 3. In rePod verbinden

1. *Optionen → Spotify* → Client-ID einfügen → **Speichern**.
2. **Mit Spotify verbinden** → im sich öffnenden Spotify-Fenster zustimmen.
   Aus Sicherheitsgründen schließen sich die Optionen danach. Einfach erneut öffnen.
3. *Optionen → Spotify*: Die Playlists und Alben einschalten, die abgespielt werden dürfen, und ihre Kategorie wählen.
   Spotify gibt Playlist-Ordner nicht an andere Apps weiter, deshalb übernehmen rePod-Kategorien diese Aufgabe.
4. Freigegebene Inhalte erscheinen in der Bibliothek neben deinen eigenen Alben, mit dem Spotify-Symbol. Ein Tipp darauf zeigt die Titel, jeder lässt sich direkt starten. Spotify gibt die Titel von Alben und von selbst erstellten Playlists heraus; andere Playlists laufen als Ganzes.

**Datenschutz:** rePod speichert nur auf dem Gerät: deine Client-ID, den Anmeldeschlüssel von Spotify aus dem Verbindungsschritt, die freigegebenen Inhalte und ihre Kategorien. Namen und Cover werden bei Bedarf von Spotify geladen und nicht gespeichert. rePod verbindet sich dafür nur mit Spotify. *Spotify trennen* löscht alles sofort.

**Wenn es nicht klappt:**

- Das Spotify-Fenster flackert und schließt sich sofort: Paketname und SHA1-Fingerabdruck im Dashboard prüfen (*Add*, dann *Save*), ein paar Minuten warten und erneut versuchen.
- „Spotify hat rePod noch nicht zugelassen“: erneut auf *Mit Spotify verbinden* tippen und bestätigen.
- Nicht alles lässt sich abspielen: Das Konto braucht Spotify Premium.

Spotify ist eine Marke der Spotify AB. rePod steht in keiner Verbindung zu Spotify und wird nicht von Spotify unterstützt.

## rePod wieder entfernen

- **Ohne Datenverlust:** *Optionen → Kiosk-Einrichtung entfernen.* rePod gibt die Geräteverwaltung ab und kann danach in Android normal deinstalliert werden.
- **Alternativ:** Gerät auf Werkseinstellungen zurücksetzen.

## Wenn es nicht klappt

- Kein QR-Scanner nach sechsmal Tippen: Das Gerät ist nicht ganz frisch zurückgesetzt, oder der Hersteller unterstützt diesen Weg nicht.
- Download- oder Prüfsummenfehler: Bitte melden, mit Gerätemodell und Android-Version.

## Prüfsummen

- Signaturzertifikat (SHA-256): `aeb0b9a93c922c39fa4334f169fd8ef30ee0b4ba1f395ba79b402bdd64efcf2b`
- Die SHA-256-Prüfsumme der APK steht bei der jeweiligen Version unter *Releases*.

## rePod unterstützen

rePod ist kostenlos, ohne Werbung, ohne Tracking und ohne Bezahlfunktionen. Wenn es dir gefällt, hilft mir deine Unterstützung, weiter daran zu arbeiten. Danke!

[![PayPal: Unterstützen](https://img.shields.io/badge/PayPal-Unterst%C3%BCtzen-f0b44c?style=for-the-badge&logo=paypal&logoColor=white&labelColor=17130f)](https://www.paypal.com/donate/?hosted_button_id=WR5F83VBGN8R2)

## Quellcode und Lizenz

Dieses Repository enthält den Quellcode von rePod; [BUILD.md](BUILD.md) erklärt (auf Englisch), wie es funktioniert und wie man es baut. rePod ist Open Source unter der [GNU General Public License v3.0](LICENSE), Copyright © 2026 Matthias Fox. Du darfst es nutzen, untersuchen, weitergeben und verändern; wer eine veränderte Version weitergibt, muss deren Quellcode unter derselben Lizenz veröffentlichen.

**Name und Logo** bleiben dem Originalprojekt vorbehalten: Veränderte Versionen müssen anders heißen und dürfen nicht den Eindruck erwecken, von diesem Projekt zu stammen (zusätzliche Bedingung nach Abschnitt 7(e) der GPL). Offizielle, signierte Versionen gibt es nur hier.

**Beiträge:** Pull Requests nehme ich derzeit nicht an. Ideen und Fehlermeldungen sind als Issues willkommen.
