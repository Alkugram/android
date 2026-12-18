import _alku_host as _host

# AlkuGram interface effects drawn natively by the app (the same on iOS and Android): a plugin turns them on and passes its settings.
# Nothing here is stored: everything a plugin turns on goes away when it is turned off, deleted or the app relaunches,
# even if on_plugin_unload doesn't undo it. Colours are "#RRGGBB" / "#AARRGGBB" strings or 0xRRGGBB numbers.

def _copy(values):
    # pocketpy's dict() takes only a list of pairs, not another dict, so copy key by key.
    copied = {}
    if values is not None:
        for key in values:
            copied[str(key)] = values[key]
    return copied

def _send(command, enabled, values):
    _host.native(command, {"enabled": enabled, "values": _copy(values), "owner": _host._owner[0]})

def set_festive(values=None):
    # NewYear Interface: falling snow and festive decorations. Keys: snow_enabled, snow_area, navbar_enabled,
    # glass_pills_enabled, profile_enabled, decor_style, garland_palette, active_glow, density, speed, wind,
    # snow_style, snow_size, snow_opacity, snow_color.
    _send("festive", True, values)

def clear_festive():
    _send("festive", False, None)

PARTICLE_KINDS = ["snow", "hearts", "stars", "confetti", "leaves", "petals", "bubbles", "sparkles", "emoji"]

def set_particles(kind="hearts", emoji=None, count=40, speed=1.0, size=1.0, opacity=0.9, colors=None, wind=0.0,
                  rise=False, spin=True, area=0):
    # Particles over the interface. kind: one of PARTICLE_KINDS; emoji: a string of emoji (one is picked per
    # particle, implies kind="emoji"); count 1-200; speed, size: multipliers; opacity 0-1; colors: a list of
    # colours (default: the kind's own); wind: px/s sideways; rise: float up instead of falling;
    # area: 0 everywhere, 1 chats only, 2 chats and the chat list.
    values = {"kind": kind, "count": count, "speed": speed, "size": size, "opacity": opacity, "wind": wind,
              "rise": rise, "spin": spin, "area": area}
    if emoji is not None:
        values["emoji"] = emoji
        if kind == "hearts":
            values["kind"] = "emoji"
    if colors is not None:
        values["colors"] = list(colors)
    _send("ui_particles", True, values)

def clear_particles():
    _send("ui_particles", False, None)

def set_screen_filter(tint=None, tint_alpha=None, vignette=0.0, grain=0.0):
    # A filter over the whole interface: tint colour with tint_alpha 0-0.8 (default 0.15), vignette 0-1,
    # film grain 0-1. Touches pass through.
    values = {"vignette": vignette, "grain": grain}
    if tint is not None:
        values["tint"] = tint
    if tint_alpha is not None:
        values["tint_alpha"] = tint_alpha
    _send("ui_filter", True, values)

def clear_screen_filter():
    _send("ui_filter", False, None)

def set_flow(colors=None, alpha=0.18, speed=1.0):
    # A flowing, shimmering gradient over the whole interface: colors is a list of 1-6 colours (None: violet, pink,
    # cyan, blue), alpha 0-0.6 how strongly it shows, speed 0.1-5. Touches pass through.
    values = {"alpha": alpha, "speed": speed}
    if colors is not None:
        values["colors"] = list(colors)
    _send("ui_flow", True, values)

def clear_flow():
    _send("ui_flow", False, None)

# Interface options a plugin may change while it is loaded. The user's own settings are untouched and come back
# when the plugin goes away. One plugin at a time: the last set_options call wins.
OPTIONS = ["hide_stories", "hide_group_avatars", "unread_count_on_avatars", "show_seconds", "show_message_ids",
           "show_deleted_mark", "dim_deleted", "show_edited_mark", "hide_tab_bar_search", "hide_wallet",
           "island_style", "island_caption", "tab_bar_items", "unread_button_mode", "disable_bot_widgets",
           "long_text_mode"]

def set_options(values):
    # e.g. set_options({"hide_stories": True, "show_seconds": True, "tab_bar_items": ["contacts", "chats", "settings"]})
    copied = _copy(values)
    if "tab_bar_items" in copied:
        copied["tab_bar_items"] = [str(item) for item in copied["tab_bar_items"]]
    _host.native("ui_options", {"values": copied, "owner": _host._owner[0]})

def clear_options():
    _host.native("ui_options", {"values": {}, "owner": _host._owner[0]})

def keep_alive(enabled=True, always=False, limit_minutes=0):
    # Keeps AlkuGram running after it is minimised (iOS plays silence, Android runs the AlkuGram background service).
    # always=False: only while something needs it (files uploading, endless activity, "always online");
    # always=True: for as long as the app is in the background (e.g. so this plugin's hooks keep working).
    # limit_minutes: stop after that many minutes in the background, 0 = no limit. Uses some battery.
    # Several plugins may ask at once; unloading the plugin withdraws its request.
    _host.native("keep_alive", {"enabled": bool(enabled), "always": bool(always), "limit_minutes": int(limit_minutes),
                                "owner": _host._owner[0]})

def clear_all():
    clear_festive()
    clear_particles()
    clear_screen_filter()
    clear_flow()
    clear_options()
    keep_alive(False)

def is_available():
    return True
