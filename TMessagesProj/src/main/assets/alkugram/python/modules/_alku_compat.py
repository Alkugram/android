import builtins

# AlkuGram: CPython str/dict methods and builtins that pocketpy 2.2 lacks, which plugins use freely.
_native_lower = str.lower
_native_upper = str.upper

def _lower_code(o):
    if 0x41 <= o and o <= 0x5A:
        return o + 32
    if (0xC0 <= o and o <= 0xDE and o != 0xD7) or (0x391 <= o and o <= 0x3AB and o != 0x3A2) or (0x410 <= o and o <= 0x42F):
        return o + 32
    if 0x400 <= o and o <= 0x40F:
        return o + 80
    if 0x100 <= o and o <= 0x17F and o % 2 == 0:
        return o + 1
    return o

def _upper_code(o):
    if 0x61 <= o and o <= 0x7A:
        return o - 32
    if (0xE0 <= o and o <= 0xFE and o != 0xF7) or (0x3B1 <= o and o <= 0x3CB and o != 0x3C2) or (0x430 <= o and o <= 0x44F):
        return o - 32
    if 0x450 <= o and o <= 0x45F:
        return o - 80
    if 0x100 <= o and o <= 0x17F and o % 2 == 1:
        return o - 1
    return o

def _is_ascii(s):
    for c in s:
        if ord(c) > 127:
            return False
    return True

def _str_lower(self):
    if _is_ascii(self):
        return _native_lower(self)
    return "".join([chr(_lower_code(ord(c))) for c in self])

def _str_upper(self):
    if _is_ascii(self):
        return _native_upper(self)
    return "".join([chr(_upper_code(ord(c))) for c in self])

str.lower = _str_lower
str.upper = _str_upper

# pocketpy's str.encode takes no arguments, so encode("utf-16-le") (how plugins count Telegram's UTF-16 entity
# offsets) raised and sent such plugins down their slow fallback.
_native_encode = str.encode

def _str_encode(self, encoding="utf-8", errors="strict"):
    enc = str(encoding).lower().replace("_", "-")
    if enc == "utf-8" or enc == "utf8":
        return _native_encode(self)
    if enc == "utf-16-le" or enc == "utf-16le" or enc == "utf-16-be" or enc == "utf-16be" or enc == "utf-16" or enc == "utf16":
        big = enc.endswith("be")
        out = [0xFF, 0xFE] if (enc == "utf-16" or enc == "utf16") else []
        for ch in self:
            o = ord(ch)
            units = [o]
            if o >= 0x10000:
                o -= 0x10000
                units = [0xD800 + (o >> 10), 0xDC00 + (o & 0x3FF)]
            for u in units:
                if big:
                    out.append(u >> 8)
                    out.append(u & 255)
                else:
                    out.append(u & 255)
                    out.append(u >> 8)
        return bytes(out)
    if enc == "ascii" or enc == "latin-1" or enc == "latin1" or enc == "iso-8859-1":
        limit = 128 if enc == "ascii" else 256
        out = []
        for ch in self:
            o = ord(ch)
            if o >= limit:
                if errors == "ignore":
                    continue
                if errors == "replace":
                    o = 63
                else:
                    raise ValueError("'" + enc + "' codec can't encode character")
            out.append(o)
        return bytes(out)
    raise ValueError("unknown encoding: " + str(encoding))

str.encode = _str_encode

def _is_letter(c):
    o = ord(c)
    if o < 128:
        return (0x41 <= o and o <= 0x5A) or (0x61 <= o and o <= 0x7A)
    if o == 0xD7 or o == 0xF7:
        return False
    return (0xC0 <= o and o <= 0x24F) or (0x370 <= o and o <= 0x3FF) or (0x400 <= o and o <= 0x52F) or (0x531 <= o and o <= 0x58F) or (0x5D0 <= o and o <= 0x5EA) or (0x620 <= o and o <= 0x64A) or (0x3040 <= o and o <= 0x30FF) or (0x4E00 <= o and o <= 0x9FFF) or (0xAC00 <= o and o <= 0xD7AF)

def _all(s, test):
    if len(s) == 0:
        return False
    for c in s:
        if not test(c):
            return False
    return True

def _str_isdigit(self):
    return _all(self, lambda c: "0" <= c and c <= "9")

def _str_isalpha(self):
    return _all(self, _is_letter)

def _str_isalnum(self):
    return _all(self, lambda c: _is_letter(c) or ("0" <= c and c <= "9"))

def _str_isspace(self):
    return _all(self, lambda c: c in " \t\n\r\x0b\x0c   ")

def _str_isupper(self):
    cased = False
    for c in self:
        if _is_letter(c):
            if c != c.upper():
                return False
            cased = True
    return cased

def _str_islower(self):
    cased = False
    for c in self:
        if _is_letter(c):
            if c != c.lower():
                return False
            cased = True
    return cased

def _str_isascii(self):
    return _is_ascii(self)

def _str_isidentifier(self):
    if len(self) == 0 or ("0" <= self[0] and self[0] <= "9"):
        return False
    return _all(self, lambda c: c == "_" or _is_letter(c) or ("0" <= c and c <= "9"))

def _str_capitalize(self):
    if len(self) == 0:
        return self
    return self[0].upper() + self[1:].lower()

def _str_title(self):
    out = []
    previous = False
    for c in self:
        letter = _is_letter(c)
        out.append(c.lower() if previous and letter else c.upper())
        previous = letter
    return "".join(out)

def _str_istitle(self):
    return len(self) > 0 and _str_title(self) == self and self.lower() != self

def _str_swapcase(self):
    return "".join([(_str_lower(c) if c != _str_lower(c) else _str_upper(c)) for c in self])

def _str_center(self, width, fill=" "):
    total = width - len(self)
    if total <= 0:
        return self
    left = total // 2 + (total & width & 1)
    return fill * left + self + fill * (total - left)

def _str_partition(self, sep):
    i = self.find(sep)
    if i < 0:
        return (self, "", "")
    return (self[:i], sep, self[i + len(sep):])

def _str_rfind(self, sub, start=0, end=None):
    if end is None:
        end = len(self)
    i = end - len(sub)
    while i >= start:
        if self[i:i + len(sub)] == sub:
            return i
        i -= 1
    return -1

def _str_rindex(self, sub, start=0, end=None):
    i = _str_rfind(self, sub, start, end)
    if i < 0:
        raise ValueError("substring not found")
    return i

def _str_rpartition(self, sep):
    i = _str_rfind(self, sep)
    if i < 0:
        return ("", "", self)
    return (self[:i], sep, self[i + len(sep):])

def _str_rsplit(self, sep=None, maxsplit=-1):
    if maxsplit is None or maxsplit < 0:
        return self.split(sep) if sep is not None else self.split()
    parts = self.split(sep) if sep is not None else self.split()
    if len(parts) <= maxsplit + 1:
        return parts
    joiner = sep if sep is not None else " "
    head = joiner.join(parts[:len(parts) - maxsplit])
    return [head] + parts[len(parts) - maxsplit:]

def _str_removeprefix(self, prefix):
    return self[len(prefix):] if prefix and self.startswith(prefix) else self

def _str_removesuffix(self, suffix):
    return self[:len(self) - len(suffix)] if suffix and self.endswith(suffix) else self

def _str_expandtabs(self, tabsize=8):
    return self.replace("\t", " " * tabsize)

def _str_translate(self, table):
    out = []
    for c in self:
        key = ord(c)
        if key in table:
            value = table[key]
            if value is None:
                continue
            out.append(chr(value) if isinstance(value, int) else value)
        else:
            out.append(c)
    return "".join(out)

def _str_maketrans(x, y=None, z=None):
    table = {}
    if y is None:
        for key in x:
            table[ord(key) if isinstance(key, str) else key] = x[key]
        return table
    for i in range(len(x)):
        table[ord(x[i])] = ord(y[i])
    if z is not None:
        for c in z:
            table[ord(c)] = None
    return table

def _str_format_map(self, mapping):
    return self.format(**mapping)

for _name, _fn in (("isdigit", _str_isdigit), ("isnumeric", _str_isdigit), ("isdecimal", _str_isdigit), ("isalpha", _str_isalpha), ("isalnum", _str_isalnum), ("isspace", _str_isspace), ("isupper", _str_isupper), ("islower", _str_islower), ("isascii", _str_isascii), ("isidentifier", _str_isidentifier), ("istitle", _str_istitle), ("capitalize", _str_capitalize), ("title", _str_title), ("swapcase", _str_swapcase), ("casefold", _str_lower), ("center", _str_center), ("partition", _str_partition), ("rpartition", _str_rpartition), ("rfind", _str_rfind), ("rindex", _str_rindex), ("rsplit", _str_rsplit), ("removeprefix", _str_removeprefix), ("removesuffix", _str_removesuffix), ("expandtabs", _str_expandtabs), ("translate", _str_translate), ("format_map", _str_format_map)):
    if not hasattr("", _name):
        setattr(str, _name, _fn)
if not hasattr(str, "maketrans"):
    str.maketrans = staticmethod(_str_maketrans)

# pocketpy pads by UTF-8 byte length; plugins align Cyrillic text in columns.
def _str_ljust(self, width, fill=" "):
    return self + fill * (width - len(self)) if width > len(self) else self

def _str_rjust(self, width, fill=" "):
    return fill * (width - len(self)) + self if width > len(self) else self

str.ljust = _str_ljust
str.rjust = _str_rjust

def _dict_setdefault(self, key, default=None):
    if key not in self:
        self[key] = default
    return self[key]

if not hasattr({}, "setdefault"):
    dict.setdefault = _dict_setdefault

def _vars(obj=None):
    return obj.__dict__

def _pow(base, exp, mod=None):
    result = base ** exp
    return result % mod if mod is not None else result

def _format(value, spec=""):
    return ("{:" + spec + "}").format(value) if spec else str(value)

def _oct(value):
    sign = "-" if value < 0 else ""
    value = abs(value)
    digits = ""
    while value > 0:
        digits = str(value % 8) + digits
        value //= 8
    return sign + "0o" + (digits or "0")

for _name, _fn in (("vars", _vars), ("pow", _pow), ("format", _format), ("oct", _oct), ("frozenset", set)):
    if not hasattr(builtins, _name):
        setattr(builtins, _name, _fn)
