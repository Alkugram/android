import json
import _alku
import _alku_compat

_plugins = {}
_send_hooks = []
_menu_items = {}
_menu_counter = [0]
_scheduled = {}
_schedule_counter = [0]
_settings_cache = {}
_loading = [None]
_current_dialog = [None]
# The plugin whose code is running now. Timers and API callbacks it starts are tagged with it, so they stop
# when the plugin is turned off or deleted, and native state it set (alkugram_ui) is undone.
_owner = [None]
_scheduled_owner = {}
_api_owner = {}

def _run_as(pid, fn, *args):
    # No try/finally: pocketpy doesn't support it.
    previous = _owner[0]
    _owner[0] = pid
    try:
        result = fn(*args)
    except Exception as e:
        _owner[0] = previous
        raise e
    _owner[0] = previous
    return result

def native(command, value):
    return _alku.native(command, json.dumps(value))

def log(pid, level, text):
    native("log", {"id": pid, "level": level, "text": text})

class Logger:
    def __init__(self, pid):
        self.pid = pid
    def _write(self, level, args):
        log(self.pid, level, " ".join([str(a) for a in args]))
    def debug(self, *args):
        self._write("debug", args)
    def info(self, *args):
        self._write("info", args)
    def warning(self, *args):
        self._write("warning", args)
    def warn(self, *args):
        self._write("warning", args)
    def error(self, *args):
        self._write("error", args)
    def exception(self, *args):
        self._write("error", args)
    def dump(self, obj):
        self._write("debug", [repr(obj)])

def _settings(pid):
    if pid not in _settings_cache:
        raw = _alku.native("settings_load", json.dumps({"id": pid}))
        values = {}
        if raw:
            values = json.loads(raw)
        _settings_cache[pid] = values
    return _settings_cache[pid]

def get_setting(pid, key, default):
    values = _settings(pid)
    if key in values:
        return values[key]
    return default

def set_setting(pid, key, value):
    values = _settings(pid)
    values[key] = value
    native("settings_save", {"id": pid, "values": values})

def register_send(plugin, priority):
    for entry in _send_hooks:
        if entry[1] == plugin.id:
            return
    _send_hooks.append([priority, plugin.id])

def add_menu_item(plugin, data):
    _menu_counter[0] += 1
    item_id = data.item_id
    if not item_id:
        item_id = plugin.id + "-" + str(_menu_counter[0])
    _menu_items[item_id] = [plugin.id, data]
    return item_id

def remove_menu_item(item_id):
    if item_id in _menu_items:
        del _menu_items[item_id]

def schedule(fn, delay_ms):
    _schedule_counter[0] += 1
    token = _schedule_counter[0]
    _scheduled[token] = fn
    if _owner[0] is not None:
        _scheduled_owner[token] = _owner[0]
    native("schedule", {"token": token, "delay": delay_ms})

def run_scheduled(payload):
    token = int(payload)
    if token in _scheduled:
        fn = _scheduled[token]
        del _scheduled[token]
        pid = _scheduled_owner.pop(token, None)
        if pid is not None and pid not in _plugins:
            return ""
        try:
            _run_as(pid, fn)
        except Exception as e:
            log(pid or "", "error", "scheduled task: " + str(e))
    return ""

_api_callbacks = {}

def register_api_callback(token, fn):
    _api_callbacks[token] = fn
    if _owner[0] is not None:
        _api_owner[token] = _owner[0]

def clear_api_callback(token):
    if token in _api_callbacks:
        del _api_callbacks[token]
    _api_owner.pop(token, None)

def api_result(payload):
    data = json.loads(payload)
    token = data.get("token")
    fn = _api_callbacks.pop(token, None)
    pid = _api_owner.pop(token, None)
    if fn is None or (pid is not None and pid not in _plugins):
        return ""
    try:
        _run_as(pid, fn, data.get("result"), data.get("error"))
    except Exception as e:
        log("", "error", "send_request: " + str(e))
    return ""

def _find_plugin_class(module):
    import base_plugin
    found = None
    for name in dir(module):
        value = getattr(module, name)
        if isinstance(value, type) and value is not base_plugin.BasePlugin and issubclass(value, base_plugin.BasePlugin):
            found = value
    return found

def load_plugin(payload):
    data = json.loads(payload)
    pid = data["id"]
    module = __import__(data["module"])
    cls = _find_plugin_class(module)
    if cls is None:
        raise ValueError("no class derived from BasePlugin")
    _loading[0] = pid
    try:
        plugin = cls()
    except Exception as e:
        _loading[0] = None
        raise e
    _loading[0] = None
    plugin.id = pid
    plugin.logger = Logger(pid)
    _plugins[pid] = plugin
    _run_as(pid, plugin.on_plugin_load)
    return "ok"

def unload_plugin(pid):
    if pid in _plugins:
        plugin = _plugins[pid]
        del _plugins[pid]
        try:
            _run_as(pid, plugin.on_plugin_unload)
        except Exception as e:
            log(pid, "error", "on_plugin_unload: " + str(e))
    for token in list(_scheduled_owner.keys()):
        if _scheduled_owner[token] == pid:
            del _scheduled_owner[token]
            if token in _scheduled:
                del _scheduled[token]
    for token in list(_api_owner.keys()):
        if _api_owner[token] == pid:
            del _api_owner[token]
            if token in _api_callbacks:
                del _api_callbacks[token]
    # Whatever native look the plugin turned on goes away with it, even if its on_plugin_unload forgot.
    native("plugin_unloaded", {"id": pid})
    i = len(_send_hooks) - 1
    while i >= 0:
        if _send_hooks[i][1] == pid:
            _send_hooks.pop(i)
        i -= 1
    for item_id in list(_menu_items.keys()):
        if _menu_items[item_id][0] == pid:
            del _menu_items[item_id]
    if pid in _settings_cache:
        del _settings_cache[pid]
    if pid in _player_handlers:
        del _player_handlers[pid]
    return ""

def has_send_hooks(payload):
    if len(_send_hooks) > 0:
        return "1"
    return ""

class SendMessageParams:
    def __init__(self, data):
        self.message = data["text"]
        self.peer = data["peer"]
        self.replyToMsg = MessageObject(data["reply"]) if data.get("reply") else None
        self.replyToTopMsg = None
        self.entities = _entities_in(data.get("entities"))
        self.caption = None
        self.notify = True
        self.scheduleDate = 0
        # AlkuGram: True keeps the reply bar above the composer after this message is sent.
        self.keep_reply = False

def _entities_in(items):
    from org.telegram.tgnet import JList, from_json
    if not items:
        return JList([])
    try:
        return from_json(items)
    except Exception:
        return JList([])

def _entities_out(value):
    from org.telegram.tgnet import to_json
    if value is None:
        return []
    try:
        items = to_json(value)
    except Exception:
        return None
    if not isinstance(items, list):
        return None
    return items

def on_send(payload):
    import base_plugin
    data = json.loads(payload)
    _current_dialog[0] = data["peer"]
    params = SendMessageParams(data)
    entities_before = _entities_out(params.entities)
    action = "keep"
    hooks = sorted(_send_hooks, key=lambda entry: -entry[0])
    for entry in hooks:
        pid = entry[1]
        if pid not in _plugins:
            continue
        try:
            result = _run_as(pid, _plugins[pid].on_send_message_hook, data["account"], params)
        except Exception as e:
            log(pid, "error", "on_send_message_hook: " + str(e))
            continue
        if result is None:
            continue
        strategy = result.strategy
        if strategy == base_plugin.HookStrategy.CANCEL:
            return json.dumps({"action": "cancel"})
        if strategy == base_plugin.HookStrategy.MODIFY or strategy == base_plugin.HookStrategy.MODIFY_FINAL:
            if result.params is not None:
                params = result.params
            action = "modify"
            if strategy == base_plugin.HookStrategy.MODIFY_FINAL:
                break
    text = params.message
    if not isinstance(text, str):
        text = data["text"]
    keep_reply = getattr(params, "keep_reply", False) == True
    reply = {"action": action, "text": text, "keep_reply": keep_reply}
    # AlkuGram: entities a plugin set (Telegram's UTF-16 offsets) go back with the text, so styled text is sent as a
    # normal local message instead of a plugin cancelling it and re-sending through the API.
    if action == "modify":
        entities_after = _entities_out(getattr(params, "entities", None))
        if entities_after is not None and entities_after != entities_before:
            reply["entities"] = entities_after
    return json.dumps(reply)

def menu_items(payload):
    result = []
    for item_id in _menu_items:
        entry = _menu_items[item_id]
        menu_data = entry[1]
        if menu_data.menu_type == payload:
            subtext = menu_data.subtext
            result.append({"id": item_id, "text": str(menu_data.text), "subtext": "" if subtext is None else str(subtext), "priority": menu_data.priority})
    result = sorted(result, key=lambda item: -item["priority"])
    return json.dumps(result)

class PeerRef:
    def __init__(self, dialog_id):
        self.user_id = 0
        self.chat_id = 0
        self.channel_id = 0
        if dialog_id > 0:
            self.user_id = dialog_id
        elif dialog_id <= -1000000000000:
            self.channel_id = -dialog_id - 1000000000000
        elif dialog_id < 0:
            self.chat_id = -dialog_id

class MessageOwner:
    def __init__(self, data):
        self.id = data["id"]
        self.message = data["text"]
        self.dialog_id = data["dialog_id"]
        self.date = data["date"]
        self.out = data["outgoing"]
        self.from_id = PeerRef(data.get("from_id") or 0)
        self.peer_id = PeerRef(data["dialog_id"])

class MessageObject:
    def __init__(self, data):
        self.messageOwner = MessageOwner(data)
        self.messageText = data["text"]
        self.data = data
    def getId(self):
        return self.data["id"]
    def getDialogId(self):
        return self.data["dialog_id"]
    def getFromChatId(self):
        return self.data["from_id"]
    def getSenderId(self):
        return self.data["from_id"]
    def getChatId(self):
        return self.data["dialog_id"]
    def isOut(self):
        return self.data["outgoing"]
    def isOutOwner(self):
        return self.data["outgoing"]

def menu_click(payload):
    data = json.loads(payload)
    item_id = data["id"]
    if item_id not in _menu_items:
        return ""
    entry = _menu_items[item_id]
    context = {"account": 0}
    if "message" in data:
        message = MessageObject(data["message"])
        context["message"] = message
        context["dialog_id"] = data["message"]["dialog_id"]
        _current_dialog[0] = data["message"]["dialog_id"]
        context["dialogId"] = data["message"]["dialog_id"]
    if entry[0] not in _plugins:
        return ""
    try:
        _run_as(entry[0], entry[1].on_click, context)
    except Exception as e:
        log(entry[0], "error", "menu item: " + str(e))
    return ""

def _setting_rows(pid):
    if pid not in _plugins:
        return []
    rows = _plugins[pid].create_settings()
    if rows is None:
        return []
    return rows

def settings(pid):
    import ui.settings as s
    result = []
    for row in _setting_rows(pid):
        kind = getattr(row, "_kind", "unknown")
        item = {"type": kind, "text": str(getattr(row, "text", "") or "")}
        subtext = getattr(row, "subtext", None)
        if subtext is not None:
            item["subtext"] = str(subtext)
        key = getattr(row, "key", None)
        if key is not None:
            item["key"] = key
            item["value"] = get_setting(pid, key, getattr(row, "default", None))
        items = getattr(row, "items", None)
        if items is not None:
            item["items"] = [str(x) for x in items]
        result.append(item)
    return json.dumps(result)

def settings_set(payload):
    data = json.loads(payload)
    pid = data["id"]
    key = data["key"]
    value = data["value"]
    # A deleted or disabled plugin keeps no settings: a page left open must not write them back.
    if pid not in _plugins:
        return ""
    set_setting(pid, key, value)
    for row in _setting_rows(pid):
        if getattr(row, "key", None) == key:
            callback = getattr(row, "on_change", None)
            if callback is not None:
                try:
                    _run_as(pid, callback, value)
                except Exception as e:
                    log(pid, "error", "on_change: " + str(e))
    return ""

# alkugram_player: the functions each plugin gave the music player (button taps, its event listener, its music
# services, result callbacks), by plugin. The app calls player_invoke to run one; unloading the plugin drops them.
_player_handlers = {}
_player_counter = [0]

def player_slot(pid):
    slot = _player_handlers.get(pid)
    if slot is None:
        slot = {"buttons": {}, "providers": {}, "listener": None, "callbacks": {}}
        _player_handlers[pid] = slot
    return slot

def player_callback(pid, fn):
    _player_counter[0] += 1
    token = _player_counter[0]
    if fn is not None:
        player_slot(pid)["callbacks"][str(token)] = fn
    return token

def player_invoke(payload):
    data = json.loads(payload)
    pid = data.get("owner")
    if pid not in _plugins or pid not in _player_handlers:
        return ""
    slot = _player_handlers[pid]
    kind = data.get("kind")
    if kind == "search" or kind == "resolve":
        provider = slot["providers"].get(data.get("provider"))
        if provider is None:
            return json.dumps({"error": "no such service"})
        try:
            if kind == "search":
                result = _run_as(pid, provider["search"], data.get("query", ""), data.get("page", 0))
                if result is None:
                    result = []
                return json.dumps(list(result))
            fn = provider.get("resolve")
            if fn is None:
                return ""
            result = _run_as(pid, fn, data.get("track"))
            if result is None:
                return ""
            return json.dumps(result)
        except Exception as e:
            log(pid, "error", "player " + str(kind) + ": " + str(e))
            return json.dumps({"error": str(e)})
    fn = None
    args = []
    if kind == "button":
        fn = slot["buttons"].get(data.get("id"))
        args = [data.get("track")]
    elif kind == "event":
        fn = slot["listener"]
        args = [data.get("event"), data.get("data")]
    elif kind == "callback":
        fn = slot["callbacks"].pop(str(data.get("token")), None)
        args = [data.get("result")]
    if fn is not None:
        try:
            _run_as(pid, fn, *args)
        except Exception as e:
            log(pid, "error", "player " + str(kind) + ": " + str(e))
    return ""

def settings_click(payload):
    data = json.loads(payload)
    rows = _setting_rows(data["id"])
    index = data["index"]
    if index < len(rows):
        callback = getattr(rows[index], "on_click", None)
        if callback is not None:
            try:
                _run_as(data["id"], callback, None)
            except Exception as e:
                log(data["id"], "error", "on_click: " + str(e))
    return ""
