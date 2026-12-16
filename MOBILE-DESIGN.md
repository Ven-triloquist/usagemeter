# UsageMeter design

## App Read
APP READ: monitor for Ven's Claude plan limits, lively data-first language, the main screen
answers "how much of my session and my week have I used, and when do they reset" at a glance.
dials: 6 · 4 · 5 (brand hero with a ring, plain motion, a handful of meters).
network: yes, fetches claude.ai: error, blocked and offline states needed.
signature element: the white session ring on the teal-to-blue header gradient.

## Dials
EXPRESSION 6 · MOTION 4 · DENSITY 5. A monitor glanced at many times a day: one big number,
the rest quieter.

## Nav Read
```
NAV READ
destinations (2): no bar: Home is the only place Ven returns to; Settings is a push
screens:
  login      first run (replaces itself with home) or push from Settings / error banner
  home       root
  settings   push from the gear in the hero
  log        push from settings
entry points: settings ← gear (hero) · login ← "Sign in again" (Settings, error banner, error state)
sheets: none · dialogs: choose account (pick one), sign out (destructive confirm)
back: system back == top-bar back; on login, back steps back inside claude.ai's pages first
deep links: none (notification and widget open home)
max taps to any core screen: 2
```

## Tokens (live in ui/Theme.kt)
- Accent: teal, #00897B light / #2EE6C5 dark
- Neutrals: cool blue-grey family (#F5F7FC / #0B1020 backgrounds)
- Header gradient: #00897B → #1565C0, used on: the home hero, the widget background
- Level colours (how full a meter is), always with a word next to them:
  good #00A389 "Plenty left" · warn #E68A00 "Getting close" · bad #E5484D "Almost at the limit"
- Categorical colours (weekly breakdown): Claude Code coral #FF7A59 · Chats teal #14B8A6 ·
  Cowork amber #FFB547 · Other slate #8A94A6
- Shapes: small 8 · medium 16 · large 24
- Type: hero = displayMedium tnum · week = headlineLarge tnum · section = labelMedium caps ·
  caption = labelMedium
- Icon style: Filled (material-icons-core) + Material Symbols drawables for the widget

## Signature elements
- Home: the session ring in the gradient hero.

## Decisions and exceptions
- 2026-12-16 No foreground service for the notification: it's re-posted at every refresh, so
  a swipe-away comes back at the next one, without keeping the app running all day.
- 2026-12-16 (0.2.0) Every screen sits in a Surface(background) so plain Text gets onBackground;
  0.1.0 had black text on the dark home screen. Home draws a background-coloured strip behind
  the status bar once the hero has scrolled away.
- 2026-12-16 (0.2.0) Unknown meter keys (e.g. maple_sundial) show as "Unnamed limit" with the
  code name as a caption, until Ven tells us what claude.ai's own page calls them.
- 2026-12-16 (0.2.1) Ven's update flow: one tap on any Update now downloads in the background
  (silent progress notification + home banner), opens Android's install prompt (or a "Tap to
  install" notification when the app is in the background) and deletes the APK once the
  installer has its copy. The pop-up no longer sends Ven to Settings first.
- 2026-12-16 Widget shows reset clock times ("Resets 17:30"), not countdowns, because it only
  redraws at refresh time; the app and the notification show live countdowns.
