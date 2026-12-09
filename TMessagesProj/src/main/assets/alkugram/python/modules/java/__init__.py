# AlkuGram: the few Chaquopy helpers that make sense without a JVM. Java classes, proxies and casts do not
# exist on iPhone.
def _android_only(name):
    raise ImportError("No module named 'android' (" + str(name) + " needs Android)")

def jclass(name):
    _android_only(name)

def dynamic_proxy(*interfaces):
    _android_only("dynamic_proxy")

def cast(cls, obj):
    return obj

def jarray(kind):
    def make(values):
        return list(values)
    return make

def jint(value):
    return int(value)

def jlong(value):
    return int(value)

def jfloat(value):
    return float(value)

def jdouble(value):
    return float(value)

def jboolean(value):
    return bool(value)

def jstr(value):
    return str(value)
