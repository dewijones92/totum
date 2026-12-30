# How people find their way in Totum

`review-pr` gives this page to whoever writes the ending of a pull request in plain words. The names are as they stand on the screen.

Totum is an app for Android phones and tablets that plays videos and podcasts.

- **Tabs at the bottom:** “Videos”, “Podcasts”, “Music”, “Queue” and “Library”.
- **“Library”** has everything else. Below “🧰 Everything in Totum” each part of the app has an icon.
- **The settings:** tap “Library”, then “Account”, then “Settings”. That is one long page, with a search box at the top.
- **Films, music and photos on the phone itself:** tap “Library”, then “📱 On this phone”.
- **The player** opens when you tap what is playing, at the bottom of the screen. The buttons for speed, volume boost and casting are there.
- **What changed:** tap “Library”, then “🗞️ What's new”.
- **Totum TV** is an app of its own, on a TV. **The home server** is a small computer at home, and not everybody has one.
- **Aerarium**, everything under `aerarium/`, is another app: a private page in the browser, for its owner only.

# When people get a change

- **The app:** with the next update after the merge. The app shows a banner when there is one. Early test versions get it first.
- **The home server** (`cli/`, `server/totum-cli/`) fetches its part by itself, soon after that update is out. The other parts of `server/` are updated by hand.
- **Aerarium:** some minutes after the merge, by itself.
