import _alku_host as _host

class HookStrategy:
    DEFAULT = 0
    CANCEL = 1
    MODIFY = 2
    MODIFY_FINAL = 3

class HookResult:
    def __init__(self, strategy=0, request=None, response=None, update=None, updates=None, params=None):
        self.strategy = strategy
        self.request = request
        self.response = response
        self.update = update
        self.updates = updates
        self.params = params

class AppEvent:
    START = "START"
    STOP = "STOP"
    PAUSE = "PAUSE"
    RESUME = "RESUME"

class MenuItemType:
    MESSAGE_CONTEXT_MENU = "MESSAGE_CONTEXT_MENU"
    DRAWER_MENU = "DRAWER_MENU"
    MAIN_MENU = "MAIN_MENU"
    CHAT_ACTION_MENU = "CHAT_ACTION_MENU"
    PROFILE_ACTION_MENU = "PROFILE_ACTION_MENU"

class MenuItemData:
    def __init__(self, menu_type=None, text="", on_click=None, item_id=None, icon=None, subtext=None, condition=None, priority=0):
        self.menu_type = menu_type
        self.text = text
        self.on_click = on_click
        self.item_id = item_id
        self.icon = icon
        self.subtext = subtext
        self.condition = condition
        self.priority = priority

class BasePlugin:
    def __init__(self):
        pid = _host._loading[0]
        self.id = pid if pid is not None else ""
        self.logger = _host.Logger(self.id)

    def on_plugin_load(self):
        pass

    def on_plugin_unload(self):
        pass

    def on_app_event(self, event_type):
        pass

    def create_settings(self):
        return []

    def get_setting(self, key, default=None):
        return _host.get_setting(self.id, key, default)

    def set_setting(self, key, value, reload_settings=False):
        _host.set_setting(self.id, key, value)

    def export_settings(self):
        settings = _host._settings(self.id)
        copied = {}
        for key in settings:
            copied[key] = settings[key]
        return copied

    def import_settings(self, settings, reload_settings=True):
        for key in settings:
            _host.set_setting(self.id, key, settings[key])

    def log(self, message):
        self.logger.info(message)

    def add_on_send_message_hook(self, priority=0):
        _host.register_send(self, priority)

    def add_hook(self, name, match_substring=False, priority=0):
        self.logger.warning("add_hook(" + str(name) + ") is not supported on iOS")

    def add_menu_item(self, data):
        return _host.add_menu_item(self, data)

    def remove_menu_item(self, item_id):
        _host.remove_menu_item(item_id)

    def on_send_message_hook(self, account, params):
        return HookResult()

    def pre_request_hook(self, request_name, account, request):
        return HookResult()

    def post_request_hook(self, request_name, account, response, error):
        return HookResult()

    def on_update_hook(self, update_name, account, update):
        return HookResult()

    def on_updates_hook(self, container_name, account, updates):
        return HookResult()
