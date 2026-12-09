import _alku_host as _host

class BulletinHelper:
    DURATION_SHORT = 1500
    DURATION_LONG = 2750
    DURATION_PROLONG = 5000

    @staticmethod
    def show_info(message, fragment=None):
        _host.native("toast", {"text": str(message)})

    @staticmethod
    def show_error(message, fragment=None):
        _host.native("toast", {"text": str(message)})

    @staticmethod
    def show_success(message, fragment=None):
        _host.native("toast", {"text": str(message)})

    @staticmethod
    def show_simple(text, icon_res_id=0, fragment=None):
        _host.native("toast", {"text": str(text)})

    @staticmethod
    def show_two_line(title, subtitle, icon_res_id=0, fragment=None):
        _host.native("toast", {"text": str(title) + "\n" + str(subtitle)})

    @staticmethod
    def show_with_button(text, icon_res_id=0, button_text="", on_click=None, fragment=None, duration=5000):
        _host.native("toast", {"text": str(text)})

    @staticmethod
    def show_undo(text, on_undo=None, on_action=None, subtitle=None, fragment=None):
        _host.native("toast", {"text": str(text)})
        if on_action is not None:
            _host.schedule(on_action, 3000)

    @staticmethod
    def show_copied_to_clipboard(message=None, fragment=None):
        _host.native("toast", {"text": str(message) if message is not None else "Copied"})

    @staticmethod
    def show_link_copied(is_private_link_info=False, fragment=None):
        _host.native("toast", {"text": "Link copied"})
