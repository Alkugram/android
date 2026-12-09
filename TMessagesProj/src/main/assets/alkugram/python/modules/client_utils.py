import json
import random
import _alku_host as _host
from org.telegram.tgnet import TLObject, JList, to_json, from_json, error_object, peer_object, ConnectionsManager

PLUGINS_QUEUE = "pluginsQueue"
STAGE_QUEUE = "stageQueue"
GLOBAL_QUEUE = "globalQueue"
EXTERNAL_NETWORK_QUEUE = "externalNetworkQueue"

def run_on_queue(fn, queue=None, delay_ms=0):
    _host.schedule(fn, delay_ms)

_api_tokens = [0]

class TL:
    def __init__(self, name, **fields):
        self.name = name
        self.fields = fields

def _plain(value):
    if isinstance(value, TL):
        data = {"_": value.name}
        for key in value.fields:
            data[key] = _plain(value.fields[key])
        return data
    return to_json(value)

def _wrap_callback(fn, converts):
    def callback(result, error):
        if converts:
            fn(from_json(result), error_object(error))
        else:
            fn(result, error)
    return callback

def send_request(request, fn=None, account=None, **kwargs):
    _api_tokens[0] += 1
    token = _api_tokens[0]
    if fn is not None:
        _host.register_api_callback(token, _wrap_callback(fn, isinstance(request, TLObject)))
    _host.native("api", {"token": token, "request": _plain(request)})
    return token

def cancel_request(token, account=None):
    _host.clear_api_callback(token)
    _host.native("api_cancel", {"token": token})
    return token

def _random_id():
    return random.randint(1, 4611686018427387903)

def _utf16_length(text):
    n = 0
    for ch in text:
        n += 2 if ord(ch) > 0xFFFF else 1
    return n

_HTML_ENTITIES = {"b": "messageEntityBold", "strong": "messageEntityBold", "i": "messageEntityItalic", "em": "messageEntityItalic", "u": "messageEntityUnderline", "ins": "messageEntityUnderline", "s": "messageEntityStrike", "strike": "messageEntityStrike", "del": "messageEntityStrike", "code": "messageEntityCode", "pre": "messageEntityPre", "tg-spoiler": "messageEntitySpoiler", "spoiler": "messageEntitySpoiler", "blockquote": "messageEntityBlockquote", "a": "a"}
_HTML_ESCAPES = {"lt": "<", "gt": ">", "amp": "&", "quot": '"', "apos": "'", "nbsp": " "}

def _attribute(attrs, name):
    index = attrs.find(name + "=")
    if index < 0:
        return None
    rest = attrs[index + len(name) + 1:]
    if rest and (rest[0] == '"' or rest[0] == "'"):
        end = rest.find(rest[0], 1)
        return rest[1:end] if end > 0 else rest[1:]
    end = rest.find(" ")
    return rest if end < 0 else rest[:end]

def parse_html(text):
    out = []
    entities = []
    stack = []
    position = 0
    i = 0
    length = len(text)
    while i < length:
        ch = text[i]
        if ch == "<":
            end = text.find(">", i)
            if end < 0:
                out.append(text[i:])
                position += _utf16_length(text[i:])
                break
            tag = text[i + 1:end].strip()
            closing = tag.startswith("/")
            if closing:
                tag = tag[1:].strip()
            space = tag.find(" ")
            name = (tag if space < 0 else tag[:space]).lower()
            attrs = "" if space < 0 else tag[space + 1:]
            if name == "br":
                out.append("\n")
                position += 1
            elif name in _HTML_ENTITIES:
                if closing:
                    k = len(stack) - 1
                    while k >= 0:
                        if stack[k][0] == name:
                            entry = stack.pop(k)
                            size = position - entry[1]
                            kind = _HTML_ENTITIES[name]
                            if size > 0:
                                if kind == "a":
                                    url = _attribute(entry[2], "href") or ""
                                    if url.startswith("tg://user?id="):
                                        user = url[len("tg://user?id="):]
                                        if user.isdigit():
                                            entities.append({"_": "inputMessageEntityMentionName", "offset": entry[1], "length": size, "user_id": int(user)})
                                    elif url:
                                        entities.append({"_": "messageEntityTextUrl", "offset": entry[1], "length": size, "url": url})
                                elif kind == "messageEntityPre":
                                    entities.append({"_": kind, "offset": entry[1], "length": size, "language": _attribute(entry[2], "class") or ""})
                                else:
                                    entities.append({"_": kind, "offset": entry[1], "length": size})
                            break
                        k -= 1
                else:
                    stack.append([name, position, attrs])
            else:
                piece = text[i:end + 1]
                out.append(piece)
                position += _utf16_length(piece)
            i = end + 1
            continue
        if ch == "&":
            end = text.find(";", i)
            if end > i and end - i <= 8:
                code = text[i + 1:end]
                value = None
                if code in _HTML_ESCAPES:
                    value = _HTML_ESCAPES[code]
                elif code.startswith("#") and code[1:].isdigit():
                    value = chr(int(code[1:]))
                if value is not None:
                    out.append(value)
                    position += _utf16_length(value)
                    i = end + 1
                    continue
        out.append(ch)
        position += 2 if ord(ch) > 0xFFFF else 1
        i += 1
    entities = sorted(entities, key=lambda e: e["offset"])
    return "".join(out), entities

def _reply_id(reply):
    if reply is None:
        return None
    if isinstance(reply, int):
        return reply
    try:
        return int(reply.getId())
    except Exception:
        pass
    try:
        return int(reply.id)
    except Exception:
        return None

def send_text(peer_id, text, replyToMsg=None, parse_mode=None, **kwargs):
    reply = _reply_id(replyToMsg)
    text = str(text)
    mode = str(parse_mode).lower() if parse_mode is not None else ""
    if mode == "html":
        message, entities = parse_html(text)
        body = {"_": "messages.sendMessage", "peer": int(peer_id), "message": message, "random_id": _random_id()}
        if entities:
            body["entities"] = entities
        if reply is not None:
            body["reply_to"] = {"_": "inputReplyToMessage", "reply_to_msg_id": reply}
        send_request(body, kwargs.get("callback"))
        return
    _host.native("send", {"peer": peer_id, "text": text, "reply": reply})

def set_keep_reply(peer_id, enabled=True):
    """AlkuGram: the reply bar in that chat stays after every sent message until turned off."""
    _host.native("keep_reply", {"peer": int(peer_id), "enabled": bool(enabled)})

def send_message(params, parse_mode=None, **kwargs):
    if "message" in params and "peer" in params:
        send_text(params["peer"], params["message"], params.get("replyToMsg"), parse_mode, callback=params.get("callback"))
        return
    _host.log("", "warning", "send_message needs peer and message")

def edit_message(message_obj, text=None, file_path=None, parse_mode=None, with_spoiler=None, **kwargs):
    peer = None
    mid = None
    try:
        peer = message_obj.getDialogId()
        mid = message_obj.getId()
    except Exception:
        pass
    if isinstance(message_obj, dict):
        peer = message_obj.get("peer", peer)
        mid = message_obj.get("id", mid)
    if peer is None or mid is None or text is None:
        _host.log("", "warning", "edit_message needs a peer, an id and text")
        return
    body = {"_": "messages.editMessage", "peer": peer, "id": mid, "message": str(text)}
    if parse_mode is not None and str(parse_mode).lower() == "html":
        message, entities = parse_html(str(text))
        body["message"] = message
        if entities:
            body["entities"] = entities
    send_request(body)

class _MessagesController:
    users = None
    chats = None

    def getUser(self, user_id):
        if user_id is None:
            return None
        if isinstance(user_id, str) and not user_id.lstrip("-").isdigit():
            return peer_object({"username": user_id.lstrip("@")})
        return peer_object({"user": int(user_id)})

    def getChat(self, chat_id):
        if chat_id is None:
            return None
        return peer_object({"chat": abs(int(chat_id))})

    def getUserOrChat(self, value):
        return self.getUser(value)

    def getInputPeer(self, dialog_id):
        import org.telegram.tgnet as tg
        dialog_id = int(dialog_id)
        if dialog_id > 0:
            peer = tg.TLRPC.TL_inputPeerUser()
            peer.user_id = dialog_id
            user = self.getUser(dialog_id)
            peer.access_hash = int(user.access_hash or 0) if user is not None else 0
            return peer
        chat = peer_object({"dialog": dialog_id})
        if chat is not None and type(chat)._tl == "channel":
            peer = tg.TLRPC.TL_inputPeerChannel()
            peer.channel_id = int(chat.id)
            peer.access_hash = int(chat.access_hash or 0)
            return peer
        peer = tg.TLRPC.TL_inputPeerChat()
        peer.chat_id = -dialog_id
        return peer

    def getInputUser(self, value):
        import org.telegram.tgnet as tg
        user_id = int(value.id) if isinstance(value, TLObject) else int(value)
        user = self.getUser(user_id)
        peer = tg.TLRPC.TL_inputUser()
        peer.user_id = user_id
        peer.access_hash = int(user.access_hash or 0) if user is not None else 0
        return peer

    def getInputChannel(self, value):
        import org.telegram.tgnet as tg
        chat_id = int(value.id) if isinstance(value, TLObject) else abs(int(value))
        chat = self.getChat(chat_id)
        peer = tg.TLRPC.TL_inputChannel()
        peer.channel_id = chat_id
        peer.access_hash = int(chat.access_hash or 0) if chat is not None else 0
        return peer

    def putUser(self, *args):
        pass
    def putUsers(self, *args):
        pass
    def putChat(self, *args):
        pass
    def putChats(self, *args):
        pass
    def getUserFull(self, *args):
        return None
    def getChatFull(self, *args):
        return None

class _UserConfig:
    def getCurrentUser(self):
        return peer_object({"self": True})
    def getClientUserId(self):
        user = self.getCurrentUser()
        return int(user.id) if user is not None else 0
    def isClientActivated(self):
        return True
    def __getattr__(self, name):
        if name == "clientUserId":
            return self.getClientUserId()
        raise AttributeError(name)

class _Fragment:
    def __init__(self, dialog_id):
        self.dialog_id = dialog_id
        self.dialogId = dialog_id
    def getDialogId(self):
        return self.dialog_id
    def getParentActivity(self):
        return None
    def getContext(self):
        return None
    def __getattr__(self, name):
        if name == "currentChat":
            if self.dialog_id is not None and self.dialog_id < 0:
                return peer_object({"dialog": self.dialog_id})
            return None
        if name == "currentUser":
            if self.dialog_id is not None and self.dialog_id > 0:
                return peer_object({"user": self.dialog_id})
            return None
        raise AttributeError(name)

_messages_controller = _MessagesController()
_user_config = _UserConfig()
_connections_manager = ConnectionsManager()

class _AccountInstance:
    def getMessagesController(self):
        return _messages_controller
    def getUserConfig(self):
        return _user_config
    def getConnectionsManager(self):
        return _connections_manager
    def getCurrentAccount(self):
        return 0

_account_instance = _AccountInstance()

def get_last_fragment():
    if _host._current_dialog[0] is None:
        return None
    return _Fragment(_host._current_dialog[0])

def get_account_instance(account=None):
    return _account_instance

def get_messages_controller(account=None):
    return _messages_controller

def get_user_config(account=None):
    return _user_config

def get_connections_manager(account=None):
    return _connections_manager

def get_send_messages_helper(account=None):
    return None
