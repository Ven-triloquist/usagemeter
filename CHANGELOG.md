# Changelog

## 0.2.3
- **Gets past claude.ai’s browser check**: when claude.ai answers with its “checking your browser” page instead of your usage, the app now repeats the request in an invisible browser that passes the check, so the numbers keep updating.
- **Right button when blocked**: if even that doesn’t get through, the banner now says Open claude.ai instead of Sign in again, because your sign-in is fine. Let the page load, then tap Continue.

## 0.2.2
- **Settings no longer jumps**: tapping Check for updates at the bottom of Settings used to move the Updates section, and the whole screen, to the top when it found a new version. It now stays where you tapped.

## 0.2.1
- **One tap to update**: Update now in the pop-up, on the home screen or in Settings starts the download straight away. You can keep using the phone; a silent notification shows the progress.
- **Install prompt comes to you**: when the download is done, Android asks you to install. If you were in another app, a “Tap to install” notification opens it.
- **No APK left behind**: the download is deleted as soon as Android’s installer has it.
- **Allowing installs continues by itself**: after you switch on “Allow from this source” and come back, the update carries on without another tap.

## 0.2.0
- **Readable in dark mode**: the week number, other limits and the breakdown were black on dark; they now use the normal text colour.
- **Status bar stays clear**: when you scroll, a strip behind the clock and icons keeps them from running into the header.
- **Unnamed limits**: limits claude.ai only sends with an internal code name now say “Unnamed limit” and show that code name underneath.
- **Updates from inside the app**: Settings → Updates downloads and installs new versions. You also get a pop-up on the home screen and, at most once per version, a notification.

## 0.1.0
- **Sign in to claude.ai** inside the app; your sign-in is stored encrypted on the phone.
- **Session ring and weekly meter** with reset times, plus any extra limits claude.ai reports.
- **Where this week went**: your week split into Claude Code, chats, Cowork and other.
- **Home-screen widget** with session, week and a refresh button.
- **Usage notification** (optional, silent) with a live countdown to the session reset.
- **Refreshes** on open, pull-down, widget button, phone unlock, and every 15/30/60 minutes.
- **Log** in Settings that you can save to Downloads when something doesn't work.
