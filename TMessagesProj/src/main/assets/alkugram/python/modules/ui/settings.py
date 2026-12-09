class _Row:
    _kind = "unknown"

class Header(_Row):
    _kind = "header"
    def __init__(self, text="", **kwargs):
        self.text = text

class Divider(_Row):
    _kind = "divider"
    def __init__(self, text=None, **kwargs):
        self.text = text

class Text(_Row):
    _kind = "text"
    def __init__(self, text="", icon=None, accent=False, red=False, on_click=None, create_sub_fragment=None, subtext=None, **kwargs):
        self.text = text
        self.icon = icon
        self.accent = accent
        self.red = red
        self.on_click = on_click
        self.subtext = subtext

class Switch(_Row):
    _kind = "switch"
    def __init__(self, key="", text="", default=False, subtext=None, icon=None, on_change=None, on_long_click=None, **kwargs):
        self.key = key
        self.text = text
        self.default = default
        self.subtext = subtext
        self.icon = icon
        self.on_change = on_change

class Input(_Row):
    _kind = "input"
    def __init__(self, key="", text="", default="", subtext=None, icon=None, on_change=None, **kwargs):
        self.key = key
        self.text = text
        self.default = default
        self.subtext = subtext
        self.icon = icon
        self.on_change = on_change

class EditText(_Row):
    _kind = "input"
    def __init__(self, key="", hint="", default="", multiline=False, max_length=None, mask=None, on_change=None, **kwargs):
        self.key = key
        self.text = hint
        self.default = default
        self.on_change = on_change

class Selector(_Row):
    _kind = "selector"
    def __init__(self, key="", text="", default=0, items=None, icon=None, on_change=None, **kwargs):
        self.key = key
        self.text = text
        self.default = default
        self.items = items if items is not None else []
        self.icon = icon
        self.on_change = on_change
