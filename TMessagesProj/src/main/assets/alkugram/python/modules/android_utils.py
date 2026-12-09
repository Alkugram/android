import _alku_host as _host

def log(text):
    _host.log("", "info", str(text))

def run_on_ui_thread(fn, delay=0):
    _host.schedule(fn, delay)

def copy_to_clipboard(text):
    _host.native("copy", {"text": str(text)})
    return True

class OnClickListener:
    def __init__(self, fn):
        self.fn = fn
