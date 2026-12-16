# UsageMeter

See how much of your Claude plan you've used: the current 5-hour session and the weekly limit,
when each resets, and where the week went (Claude Code, chats, Cowork). On the app's main
screen, in a home-screen widget, and optionally in a silent notification.

**Status: early version (0.x).**

## How it works
- You sign in on claude.ai's own page inside the app (use "Continue with email"; Google
  sign-in doesn't work inside apps). The app keeps the website's session cookie, encrypted
  with a key in the phone's Android Keystore.
- It reads the same numbers as claude.ai's usage page, from the website's own undocumented
  endpoints (`/api/organizations` and `/api/organizations/<id>/usage`). These can change
  without notice, and automated access to them isn't something Anthropic supports.
- Refreshes: when you open the app or pull down, from the widget's button, when you unlock
  the phone (at most every 5 minutes), and in the background every 15, 30 or 60 minutes.
- Nothing is sent anywhere except claude.ai. The app also asks GitHub for new versions of itself (Settings → Updates).

## Install
1. On your phone, open the **latest release** on the Releases page and download `UsageMeter-<version>.apk`.
2. Install it (allow installing from your browser when Android asks). New versions install over the old one.

See `CHANGELOG.md` for what changed in each version.
