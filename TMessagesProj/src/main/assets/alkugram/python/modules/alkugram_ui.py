import _alku_host as _host

# AlkuGram (iOS) interface effects drawn natively by the app: a plugin turns them on and passes its settings.

def set_festive(values=None):
    # NewYear Interface: falling snow and festive decorations. Keys: snow_enabled, snow_area, navbar_enabled,
    # glass_pills_enabled, profile_enabled, decor_style, garland_palette, active_glow, density, speed, wind,
    # snow_style, snow_size, snow_opacity, snow_color.
    # pocketpy's dict() takes only a list of pairs, not another dict, so copy key by key.
    copied = {}
    if values is not None:
        for key in values:
            copied[str(key)] = values[key]
    _host.native("festive", {"enabled": True, "values": copied})

def clear_festive():
    _host.native("festive", {"enabled": False, "values": {}})

def is_available():
    return True
