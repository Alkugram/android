import _alku_host as _host

class Thread:
    def __init__(self, target=None, args=(), kwargs=None, daemon=None, name=None):
        self.target = target
        self.args = args
        self.kwargs = kwargs if kwargs is not None else {}
    def start(self):
        target = self.target
        args = self.args
        kwargs = self.kwargs
        if target is not None:
            _host.schedule(lambda: target(*args, **kwargs), 0)
    def join(self, timeout=None):
        pass

class Lock:
    def acquire(self, blocking=True, timeout=-1):
        return True
    def release(self):
        pass
    def __enter__(self):
        return self
    def __exit__(self, a, b, c):
        return False

RLock = Lock

class Timer:
    def __init__(self, interval, function, args=None, kwargs=None):
        self.interval = interval
        self.function = function
        self.args = args if args is not None else []
        self.kwargs = kwargs if kwargs is not None else {}
    def start(self):
        fn = self.function
        args = self.args
        kwargs = self.kwargs
        _host.schedule(lambda: fn(*args, **kwargs), int(self.interval * 1000))
    def cancel(self):
        pass
