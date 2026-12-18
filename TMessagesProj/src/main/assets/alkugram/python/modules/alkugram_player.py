import _alku_host as _host

# AlkuGram music player API (same on iOS and Android), the same as JavaScript's AlkuGram.player.
# Everything a plugin sets up here (style, buttons, listener, music services, its playlist) goes away when the plugin
# is turned off, reloaded or deleted. Colours are "#RRGGBB" / "#AARRGGBB" strings or 0xRRGGBB numbers.
# The music-service part (register_provider, open_search, play_tracks, send_track) is off in App Store builds:
# info()["providers"] says whether it works.

def _pid():
    pid = _host._owner[0]
    if pid is None:
        pid = _host._loading[0]
    return pid

def _call(command, payload=None):
    data = {}
    if payload is not None:
        for key in payload:
            data[str(key)] = payload[key]
    data["owner"] = _pid()
    return _host.native("player." + command, data)

def _json(raw):
    if raw is None or raw == "":
        return None
    import json
    return json.loads(raw)

# --- Look ---

def set_style(accent=None, background=None, background_alpha=None, button_style=None, text_color=None,
              cover_radius=None, gradient=None, flow_speed=None, cover_animation=None):
    # accent: colour of the progress bar, the play button and active buttons (also in the mini player);
    # background: "cover" (the cover's colour, default), "theme" (plain blur) or a colour;
    # background_alpha 0-1; button_style: "default", "filled", "outline", "minimal"; text_color: titles and icons;
    # cover_radius: corners of the large cover in points. background="flow": a flowing, shimmering gradient of
    # gradient (a list of 1-6 colours) at flow_speed (0.1-5). cover_animation: "pulse", "spin" (a round cover turning
    # like a record), "float" or "none"; it runs only while music plays. The last plugin to call set_style wins.
    values = {}
    if accent is not None:
        values["accent"] = accent
    if background is not None:
        values["background"] = background
    if background_alpha is not None:
        values["background_alpha"] = background_alpha
    if button_style is not None:
        values["button_style"] = button_style
    if text_color is not None:
        values["text_color"] = text_color
    if cover_radius is not None:
        values["cover_radius"] = cover_radius
    if gradient is not None:
        values["gradient"] = list(gradient)
    if flow_speed is not None:
        values["flow_speed"] = flow_speed
    if cover_animation is not None:
        values["cover_animation"] = cover_animation
    if len(values) == 0:
        values["background"] = "cover"
    _call("style", {"values": values})

def clear_style():
    _call("style", {"values": {}})

# --- Buttons in the full-screen player (the row under the cover) ---

def add_button(button_id, title, on_click, icon=None):
    # on_click(track): track is current()["track"] (or None). icon: an SF Symbol name, e.g. "heart".
    _host.player_slot(_pid())["buttons"][str(button_id)] = on_click
    _call("add_button", {"id": str(button_id), "title": str(title), "icon": icon})

def remove_button(button_id):
    _host.player_slot(_pid())["buttons"].pop(str(button_id), None)
    _call("remove_button", {"id": str(button_id)})

# --- Events ---

def on_event(fn, position=False):
    # fn(event, data). event: "track" (another track), "play", "pause", "stop", and once a second while playing
    # "position" if position=True. data: {"track": {...}, "playing", "position", "duration", "rate"}.
    # track["source"] is "telegram" (title, performer, duration, chat_id, message_id) or "plugin" (the dict the
    # plugin gave, with "plugin" and "provider").
    _host.player_slot(_pid())["listener"] = fn
    _call("listen", {"enabled": True, "position": bool(position)})

def off_events():
    _host.player_slot(_pid())["listener"] = None
    _call("listen", {"enabled": False})

# --- Control ---

def current():
    # The playing track and state, or None.
    data = _json(_call("current"))
    if data is None or "track" not in data:
        return None
    return data

def play():
    _call("control", {"action": "play"})

def pause():
    _call("control", {"action": "pause"})

def toggle():
    _call("control", {"action": "toggle"})

def next():
    _call("control", {"action": "next"})

def previous():
    _call("control", {"action": "previous"})

def seek(seconds):
    _call("control", {"action": "seek", "value": float(seconds)})

def stop():
    _call("control", {"action": "stop"})

def info():
    return _json(_call("info"))

# --- Music services ---
# A track is a dict: {"id", "title", "performer", "duration" (s), "artwork" (image URL), "url" (stream or file URL),
# "headers" (dict, sent with the stream request), "mime_type"} plus anything the plugin wants to keep in it.

def register_provider(provider_id, name, search, resolve=None, icon=None):
    # search(query, page) -> list of tracks (page starts at 0; return [] when there are no more).
    # resolve(track) -> track with "url" (and "headers"), for services whose stream links expire; called right
    # before the track plays or is sent. Both run on the plugin queue and may use requests.
    slot = _host.player_slot(_pid())
    slot["providers"][str(provider_id)] = {"search": search, "resolve": resolve}
    _call("register_provider", {"id": str(provider_id), "name": str(name), "icon": icon, "resolve": resolve is not None})

def unregister_provider(provider_id):
    _host.player_slot(_pid())["providers"].pop(str(provider_id), None)
    _call("unregister_provider", {"id": str(provider_id)})

def open_search(provider_id=None, query=None):
    # The app's search screen for the plugin's service: a tap plays, the paper plane sends to a chat.
    _call("open_search", {"provider": provider_id, "query": query})

def add_tab(provider_id=None):
    # Puts the service on the bottom bar as its own tab (its start page: search with an empty query), if the bar
    # has room. The user can also add or remove it in Settings > Bottom Bar; the tab goes away with the plugin.
    _call("add_tab", {"provider": provider_id})

def remove_tab(provider_id=None):
    _call("remove_tab", {"provider": provider_id})

def play_tracks(tracks, start=0, provider=None, open_player=True):
    # Plays the tracks in the Telegram player as a playlist, from tracks[start]. provider: the service id whose
    # resolve() is used for tracks without "url".
    _call("play", {"tracks": list(tracks), "start": int(start), "provider": provider, "open": bool(open_player)})

def send_track(track, peer=None, provider=None, on_result=None):
    # Downloads the track and sends it as audio. Without peer the user picks the chat. on_result(dict) gets
    # {"ok": True, "chat_id": ...} or {"error": "..."}.
    token = _host.player_callback(_pid(), on_result)
    _call("send", {"track": track, "peer": peer, "provider": provider, "token": token})

# --- Logging in ---

def open_auth(url, callback_scheme, on_result, ephemeral=False):
    # Opens the service's login page (ASWebAuthenticationSession); the user logs in there. When the page redirects
    # to callback_scheme://..., on_result({"url": "callback_scheme://...?code=..."}) is called, otherwise
    # on_result({"error": "cancelled" | ...}). For a service that redirects to a web page instead, pass that
    # address as callback_scheme ("https://music.yandex.ru/"): the login opens in an in-app web view, which stops at
    # the first page starting with it and passes its full URL (with #access_token=...). Keep tokens in the plugin's
    # own settings.
    token = _host.player_callback(_pid(), on_result)
    _call("auth", {"url": url, "scheme": callback_scheme, "ephemeral": bool(ephemeral), "token": token})

def open_url(url):
    # Opens a web page (Safari inside the app on iOS, the browser on Android).
    _call("open_url", {"url": url})
