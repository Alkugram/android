import json
import _alku_host as _host

IGNORECASE = 2
I = 2
LOCALE = 4
L = 4
MULTILINE = 8
M = 8
DOTALL = 16
S = 16
UNICODE = 32
U = 32
VERBOSE = 64
X = 64
ASCII = 256
A = 256
NOFLAG = 0

class Match:
    def __init__(self, string, spans, names):
        self.string = string
        self._spans = spans
        self._names = names
    def group(self, index=0):
        if isinstance(index, str):
            index = self._names[index]
        span = self._spans[index]
        if span is None:
            return None
        return self.string[span[0]:span[1]]
    def groups(self):
        return tuple([self.group(i) for i in range(1, len(self._spans))])
    def groupdict(self):
        result = {}
        for name in self._names:
            result[name] = self.group(self._names[name])
        return result
    def start(self, index=0):
        return self._spans[index][0]
    def end(self, index=0):
        return self._spans[index][1]
    def span(self, index=0):
        return (self._spans[index][0], self._spans[index][1])
    def __getitem__(self, index):
        return self.group(index)

def _call(op, pattern, string, flags, extra=None):
    payload = {"op": op, "pattern": pattern, "string": string, "flags": flags}
    if extra is not None:
        payload["extra"] = extra
    result = json.loads(_host.native("re", payload))
    if "error" in result:
        raise ValueError(result["error"])
    return result

def _match(op, pattern, string, flags):
    result = _call(op, pattern, string, flags)
    if result["spans"] is None:
        return None
    return Match(string, result["spans"], result["names"])

def search(pattern, string, flags=0):
    return _match("search", pattern, string, flags)

def match_(pattern, string, flags=0):
    return _match("match", pattern, string, flags)

def fullmatch(pattern, string, flags=0):
    return _match("fullmatch", pattern, string, flags)

def findall(pattern, string, flags=0):
    return _call("findall", pattern, string, flags)["items"]

def finditer(pattern, string, flags=0):
    result = _call("finditer", pattern, string, flags)
    return [Match(string, spans, result["names"]) for spans in result["items"]]

def split(pattern, string, maxsplit=0, flags=0):
    return _call("split", pattern, string, flags, maxsplit)["items"]

def sub(pattern, repl, string, count=0, flags=0):
    if callable(repl):
        pieces = []
        last = 0
        done = 0
        for m in finditer(pattern, string, flags):
            if count and done >= count:
                break
            pieces.append(string[last:m.start()])
            pieces.append(str(repl(m)))
            last = m.end()
            done += 1
        pieces.append(string[last:])
        return "".join(pieces)
    return _call("sub", pattern, string, flags, {"repl": repl, "count": count})["text"]

def escape(text):
    return _call("escape", "", text, 0)["text"]

class Pattern:
    def __init__(self, pattern, flags=0):
        self.pattern = pattern
        self.flags = flags
    def search(self, string):
        return search(self.pattern, string, self.flags)
    def match_(self, string):
        return match_(self.pattern, string, self.flags)
    def fullmatch(self, string):
        return fullmatch(self.pattern, string, self.flags)
    def findall(self, string):
        return findall(self.pattern, string, self.flags)
    def finditer(self, string):
        return finditer(self.pattern, string, self.flags)
    def split(self, string, maxsplit=0):
        return split(self.pattern, string, maxsplit, self.flags)
    def sub(self, repl, string, count=0):
        return sub(self.pattern, repl, string, count, self.flags)

def compile(pattern, flags=0):
    return Pattern(pattern, flags)
