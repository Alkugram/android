def Integer(value=0):
    return int(value)

def Long(value=0):
    return int(value)

def Boolean(value=False):
    return bool(value)

def String(value=""):
    return str(value)

def Double(value=0.0):
    return float(value)

def Float(value=0.0):
    return float(value)

class System:
    @staticmethod
    def currentTimeMillis():
        import time
        return int(time.time() * 1000)
