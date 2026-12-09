import json
import _alku_host as _host

# AlkuGram: Android's TLRPC classes, emulated. `TLRPC.TL_contacts_resolveUsername()` is a Python object of a
# class made on first use; `send_request` turns it into the JSON request AlkuGram's API bridge sends, and turns
# the JSON reply back into these objects. Unset TL fields read as None, like Java's null/0/false.

def _is_field(name):
    if not name or name[0] == "_":
        return False
    for ch in name:
        if not (ch == "_" or ("a" <= ch and ch <= "z") or ("0" <= ch and ch <= "9")):
            return False
    return True

class TLObject:
    _tl = ""
    _java = ""
    _abstract = True
    _vectors = ()
    _optional_vectors = ()

    def __init__(self):
        for name in type(self)._vectors:
            setattr(self, name, JList())

    def __getattr__(self, name):
        if _is_field(name):
            return None
        raise AttributeError(name)

    def __repr__(self):
        return "<" + str(type(self)._java) + ">"

class TLError(TLObject):
    _java = "TL_error"
    _tl = "error"

    def __init__(self, code=0, text=""):
        self.code = code
        self.text = text

    def __str__(self):
        return str(self.text)

class JList:
    def __init__(self, items=None):
        self.items = [] if items is None else list(items)
    def size(self):
        return len(self.items)
    def get(self, index):
        return self.items[index]
    def set(self, index, value):
        self.items[index] = value
    def add(self, a, b=None):
        if b is None:
            self.items.append(a)
        else:
            self.items.insert(a, b)
        return True
    def append(self, value):
        self.items.append(value)
    def addAll(self, values):
        for value in values:
            self.items.append(value)
    def remove(self, value):
        if isinstance(value, int) and not isinstance(value, bool) and value < len(self.items):
            return self.items.pop(value)
        if value in self.items:
            self.items.remove(value)
    def isEmpty(self):
        return len(self.items) == 0
    def contains(self, value):
        return value in self.items
    def indexOf(self, value):
        return self.items.index(value) if value in self.items else -1
    def clear(self):
        self.items = []
    def __len__(self):
        return len(self.items)
    def __getitem__(self, index):
        return self.items[index]
    def __iter__(self):
        return iter(self.items)
    def __repr__(self):
        return repr(self.items)

_classes = {}
_ns = {}

def _class(java_name):
    cls = _classes.get(java_name)
    if cls is not None:
        return cls
    base = TLObject
    info = None
    if java_name.startswith("TL_"):
        raw = _host._alku.native("tl_info", json.dumps({"java": java_name}))
        if raw:
            info = json.loads(raw)
            result_type = info.get("type")
            if result_type and not info.get("function"):
                base = _class(result_type.replace(".", "_"))
    _ns["_B"] = base
    exec("class " + java_name + "(_B):\n    pass\n", _ns)
    cls = _ns[java_name]
    cls._java = java_name
    cls._abstract = not java_name.startswith("TL_")
    if info is not None:
        cls._tl = info["name"]
        cls._vectors = tuple(info.get("vectors") or [])
        cls._optional_vectors = tuple(info.get("optionalVectors") or [])
    elif java_name.startswith("TL_"):
        cls._tl = java_name[3:]
    _classes[java_name] = cls
    return cls

class _TLRPCNamespace:
    def __getattr__(self, name):
        if name.startswith("__"):
            raise AttributeError(name)
        return _class(name)

TLRPC = _TLRPCNamespace()

class ConnectionsManager:
    RequestFlagEnableUnauthorized = 1
    RequestFlagFailOnServerErrors = 2
    RequestFlagCanCompress = 4
    RequestFlagWithoutLogin = 8
    RequestFlagTryDifferentDc = 16
    RequestFlagForceDownload = 32
    RequestFlagInvokeAfter = 64
    RequestFlagNeedQuickAck = 128
    ConnectionTypeGeneric = 1

    def sendRequest(self, request, callback=None, flags=None, connection_type=None):
        import client_utils
        return client_utils.send_request(request, callback)

    def cancelRequest(self, token, notify=False):
        import client_utils
        client_utils.cancel_request(token)

_CHANNEL_SHIFT = 1000000000000

def to_json(value):
    if isinstance(value, TLObject):
        cls = type(value)
        name = cls._tl
        data = {"_": name}
        for key, item in value.__dict__.items():
            if key.startswith("_") or item is None:
                continue
            if isinstance(item, JList) and len(item.items) == 0 and key in cls._optional_vectors:
                continue
            data[key] = to_json(item)
        # Input peers built by hand often carry no access hash; the API bridge fills it in from a dialog id.
        if not data.get("access_hash"):
            if name == "inputPeerUser" or name == "inputUser":
                return int(data.get("user_id") or 0)
            if name == "inputPeerChannel" or name == "inputChannel":
                return -_CHANNEL_SHIFT - int(data.get("channel_id") or 0)
        if name == "inputPeerChat":
            return -int(data.get("chat_id") or 0)
        if name == "inputPeerSelf" or name == "inputUserSelf":
            return "self"
        return data
    if isinstance(value, JList):
        return [to_json(item) for item in value.items]
    if isinstance(value, (list, tuple)):
        return [to_json(item) for item in value]
    if isinstance(value, dict):
        data = {}
        for key in value:
            data[key] = to_json(value[key])
        return data
    if isinstance(value, bool):
        return value
    if isinstance(value, int) and (value > 9007199254740991 or value < -9007199254740991):
        return str(value)
    return value

def _is_long_key(key):
    return key == "id" or key == "access_hash" or key == "hash" or key.endswith("_id") or key.endswith("_hash")

def from_json(value, key=None):
    if isinstance(value, dict):
        name = value.get("_")
        if name is None:
            data = {}
            for k in value:
                data[k] = from_json(value[k], k)
            return data
        obj = _class("TL_" + name.replace(".", "_"))()
        for k in value:
            if k != "_":
                setattr(obj, k, from_json(value[k], k))
        return obj
    if isinstance(value, list):
        return JList([from_json(item, key) for item in value])
    if isinstance(value, str) and key is not None and _is_long_key(key):
        text = value[1:] if value.startswith("-") else value
        if text.isdigit():
            return int(value)
    return value

def error_object(error):
    if error is None:
        return None
    if isinstance(error, dict):
        return TLError(error.get("code", 400), error.get("text", ""))
    return TLError(400, str(error))

def peer_object(query):
    raw = _host._alku.native("peer_info", json.dumps(query))
    if not raw:
        return None
    return from_json(json.loads(raw))

class TLRPCUtils:
    pass
