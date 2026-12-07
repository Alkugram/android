## AlkuGram: custom build on top of Telegram iOS (layer 228)

- Build with Xcode 27: min iOS 15, relaxed deprecation/capture diagnostics, personal-team device config
- Launch fixes: app-group fallback, iOS 27 keyboard window lookup, scene lifecycle forwarding,
  release-like backup DC discovery delay, dedupe recently used inline bots
- AlkuGram menu in chat list header: spy mode (no read receipts), ghost mode (no online status)
- Keep deleted and self-destructing incoming messages (trash marker), edit history with struck-through
  previous texts, message times with seconds
- Liquid-glass message bubbles and opacity setting
- Round video: ultra-wide 0.5x in multi-cam mode, pinch returns to 1x
- App display name AlkuGram

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## Update MTProto API to layer 229

- Add build-system/tlgen: TL -> Swift generator matching TelegramApi's generated format
  (validated byte-for-byte against the existing layer-228 code) and apply_layer.py, which applies
  only the schema diff so iOS-specific API additions are preserved
- Regenerate changed/added API types and methods; bump currentLayer to 229
- New keyboard button model (ButtonType / InlineButtonType), incl. disabled inline buttons
- Rich messages: inline text buttons, page button rows, page documents, collapsed blockquotes
- Service message for joining via a community; ephemeral messages with optional peer

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram 12.9.2: new chat features, customization and own app identity

- Own api_id and a public release configuration; AlkuGram app icon
- One-time welcome sheet after sign-in; @Alkugram promoted first in similar channels
- Group avatars show unread count of the private chat with that member
- Long-press Send: "send several times" with count and interval (s/ms)
- Chat header activity menu: persistent typing / sticker / voice / round video /
  upload / game status, plus an "always online" toggle
- Outgoing forwards keep a local source reference with a jump-to-original button
- Editable title / performer when sending audio files
- Exact channel view counts with dot-separated thousands
- Appearance toggles: seconds in time, deleted/edited marks, dimmed deleted,
  edit history, hide group avatars, hide stories
- Round video tooltip mentions the 0.5x zoom

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: 3D logo header, build numbering, context menu above keyboard

- AlkuGram settings header: the logo as a 3D coin driven by the Telegram
  Premium star scene (spring spin, idle re-spins, drag/tap, particle bursts)
  with particles recolored to the logo's blue palette; shows version and
  build number
- ItemList header items are inserted below the navigation bar so the back
  button stays visible above large animated headers
- Make.py: --buildNumber=auto hands out sequential build numbers
  (build-input/alkugram-build-number)
- iOS 27: find the keyboard window among UIKit-internal windows too, so
  message context menus are presented above the keyboard again

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: keep at most 10 previous versions in message edit history

Bots that edit a message every few seconds (price tickers) grew the stored
history without bound, bloating the database and slowing every edit.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: button context menu, user ID in profile, rating levels, hide ads

- Long-pressing an inline button opens a context menu anchored to the
  button: URL buttons get open / open in browser / copy / reading list,
  other buttons show their value (callback key, inline query, payload,
  web app URL, profile ID) with copy, plus "copy button name". Setting
  "Меню у кнопок ботов" switches back to the classic action sheet.
- Profile info card starts with the numeric user ID; tap copies it.
- Own rating sheet: exact date, amount and resulting level of pending
  points, and a list of upcoming levels up to 100 with the stars still
  missing (thresholds table; server values override current/next level).
- Setting "Отключить рекламу" skips sponsored channel messages, video ads
  in the media viewer and sponsored search results.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: Dynamic Island decoration

A pass-through overlay window draws a capsule around the island, sized from
the safe area so it fits every island iPhone (hidden on notched models and
in landscape). The cutout hides its middle live; screenshots show the full
design with the "AlkuGram" label. Styles: picture (anime eyes), black,
neon ring, animated gradient; optional caption strip below the island.
Also keeps the rating countdown on one line.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: keep the island design inside the cutout, support notched iPhones

The design is inset within the Dynamic Island so it is hidden live and only
shows in screenshots; iPhone X to 17e notch outlines (from the simulator
screen masks) get the same treatment. Optional caption strip below.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: island settings in Appearance, background keep-alive

- "Островок" screen in Settings ▸ Appearance (and the AlkuGram menu); the
  "off" option is gone, older stored values fall back to the picture style.
- "Работа в фоне": while messages are being sent, a chat activity is kept
  alive or "always online" is on, the app plays silence through a mixable
  audio session so iOS does not suspend it; the wakeup manager treats this
  like active audio and keeps the connection up. Steps aside while Telegram
  plays its own audio.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: "Фоновая активность" settings screen with a master switch

A new item in the main Settings list (island icon) opens the screen: the
master switch turns off everything that runs after the app is backgrounded
(background time extensions, continued-processing upload tasks, keep-alive);
the keep-alive toggle moves here, and Live Activity options (when to show,
which blocks) are prepared for the upcoming Dynamic Island extension.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: Live Activity in the Dynamic Island, hide Wallet

- New AlkuLiveActivityExtension (WidgetKit, own bundle id, no app groups,
  built with Xcode-managed signing even with --disableExtensions) draws the
  compact/expanded island and lock screen views.
- The app starts/updates/ends the activity: uploads (count, %, speed,
  remaining time, cancel), downloads, kept-alive chat activity (timer,
  stop), quick toggles (spy/ghost/always online), connection state and
  time in background, unread count; blocks and "always" follow settings.
  Buttons are tg://alkugram/… links handled before Telegram's URL routing.
- "Скрыть Wallet" hides the @wallet mini app from the Settings list.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: triple tap sets three reactions, cleaner expanded island

- Settings ▸ Appearance ▸ Stickers and Emoji ▸ Quick Reaction gets a
  "Тройное нажатие" section: a switch and three reaction slots (the emoji
  picker gains an optional callback so the choice is returned instead of
  becoming the quick reaction).
- A tap right after a double tap on the same message replaces the quick
  reaction with the three configured ones (no delay added to double tap;
  paid star reactions are never sent by the gesture).
- Expanded Dynamic Island: no title row or duplicate connection label, side
  padding so the toggle pills are not clipped by the island corners.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: cache limit really enforced, storage breakdown, 1337 accounts, 2/3 taps

- TimeBasedCleanup: the size limit also covers the derived caches
  (thumbnails, video frames, rendered sticker/emoji frames) when media is
  kept forever — they used to be skipped and grew without bound — and the
  check repeats every 30 minutes instead of once per launch.
- "Подробно о памяти" (Data and Storage): sizes of the message database,
  downloaded media, animation frames, previews, temp cache, indexes, other
  accounts and shared app data, with buttons to clear the derived caches;
  explains what the stock "Other/Misc" is.
- Account limit raised to 1337 (was 3, or 4 with Premium).
- With triple tap enabled, the double-tap quick reaction waits 0.45 s so a
  third tap can replace it with the three configured reactions.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: full storage breakdown, @-mention bots, App Store restrictions, paid msgs

- Storage Usage lists every data type as its own colored, selectable row
  (no merged "Other"): voice/video messages, sticker/emoji frames, previews,
  messages, chats, logs — measured on disk (dbstat enabled in SQLCipher for
  per-table database sizes). Clearing "Сообщения" drops local history but
  keeps every cloud chat (newest message stays, the rest becomes a hole
  that reloads from the server; secret chats untouched), then vacuums.
  "Чаты" is shown but never cleared. The Data and Storage row uses the
  same total. The separate "Подробно о памяти" screen is removed.
- "@" suggestions: at most N recent inline bots for a bare "@" (setting,
  default 3; typing still finds all), contacts right below the bots.
- iOS-only peer restrictions (App Store guideline 1.1) are ignored; "all"
  platform restrictions still apply.
- Paid messages: "don't ask again" is stored for the chat itself (was the
  linked channel) and no longer reset by an unloaded balance; group profile
  gets "Подтверждение платных сообщений" to switch back.
- "Правки и удаления у ботов" (off by default): bots' edits and deletions
  are no longer tracked and their stored edit history is hidden.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: ignore iOS-only restrictions on individual messages too

Messages in channels restricted for iOS (App Store guideline 1.1) were
still replaced with "This message couldn't be displayed on your device".

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: real files and inline buttons in rich messages

Layer-229 rich messages put files and button rows inside the rich page,
where this beta's renderer draws them as a label and plain links. A file
(when the message has no other media) now becomes the message's regular
attachment and button rows become inline keyboard buttons — both when
storing new messages and at display time for already stored ones.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: LARP settings — visual-only badges and phone on own profile

A LARP item in Settings: official Telegram badge, an organization badge
(any custom emoji plus "verified by the organization" footer), and the
phone number shown as real / hidden / custom. Applied only to the
account's own profile and settings header on this device, live, with the
real values kept so every option can be switched back.

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

## AlkuGram: JavaScript plugins

Plugins are .js files with a "// @name …" header, each running in its own
JavaScriptCore context and reaching the app only through the AlkuGram
object: onOutgoing (rewrite or cancel text before sending), onIncoming
(new incoming messages), addMessageAction (message context menu), plus
sendMessage, react, notify, toast, copy, per-plugin storage and console.

"Плагины" in the AlkuGram menu lists installed plugins (enable, delete,
copy code), installs from the clipboard and ships two examples
(commands; keywords + character count). Long-pressing a .js file in a chat
offers "Установить плагин".

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>

