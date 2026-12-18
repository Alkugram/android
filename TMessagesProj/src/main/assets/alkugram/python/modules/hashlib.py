import _alku_host as _host

# hashlib: md5, sha1, sha256 and sha512 computed natively (CryptoKit on iOS, MessageDigest on Android). update() takes str (UTF-8) or bytes.

class _Hash:
    def __init__(self, name, data=None):
        self.name = name
        self._parts = []
        if data is not None:
            self.update(data)

    def update(self, data):
        if isinstance(data, str):
            self._parts.append(data.encode())
        else:
            self._parts.append(bytes(data))

    def _joined(self):
        result = b""
        for part in self._parts:
            result = result + part
        return result

    def hexdigest(self):
        return _host.native("hash", {"algorithm": self.name, "bytes": list(self._joined())})

    def digest(self):
        hexed = self.hexdigest()
        return bytes([int(hexed[i:i + 2], 16) for i in range(0, len(hexed), 2)])

    def copy(self):
        other = _Hash(self.name)
        other._parts = list(self._parts)
        return other

def md5(data=None):
    return _Hash("md5", data)

def sha1(data=None):
    return _Hash("sha1", data)

def sha256(data=None):
    return _Hash("sha256", data)

def sha512(data=None):
    return _Hash("sha512", data)

def new(name, data=None):
    return _Hash(str(name).lower(), data)
