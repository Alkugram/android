import json
import _alku_host as _host

class RequestException(Exception):
    pass

class Response:
    def __init__(self, data):
        self.status_code = data["status"]
        self.text = data["text"]
        self.url = data["url"]
        self.headers = data["headers"]
        self.ok = 200 <= self.status_code < 400
    def json(self):
        return json.loads(self.text)
    def raise_for_status(self):
        if not self.ok:
            raise RequestException("HTTP " + str(self.status_code))

def request(method, url, params=None, data=None, json_body=None, headers=None, timeout=15, **kwargs):
    if "json" in kwargs:
        json_body = kwargs["json"]
    body = None
    # pocketpy's dict() takes only a list of pairs, not another dict.
    all_headers = {}
    if headers is not None:
        for key in headers:
            all_headers[key] = headers[key]
    if json_body is not None:
        body = json.dumps(json_body)
        all_headers["Content-Type"] = "application/json"
    elif data is not None:
        if isinstance(data, dict):
            parts = []
            for key in data:
                parts.append(str(key) + "=" + str(data[key]))
            body = "&".join(parts)
            all_headers["Content-Type"] = "application/x-www-form-urlencoded"
        else:
            body = str(data)
    raw = _host.native("http", {"method": method, "url": url, "params": params, "body": body, "headers": all_headers, "timeout": timeout})
    result = json.loads(raw)
    if "error" in result:
        raise RequestException(result["error"])
    return Response(result)

def get(url, params=None, **kwargs):
    return request("GET", url, params=params, **kwargs)

def post(url, data=None, json=None, **kwargs):
    return request("POST", url, data=data, json_body=json, **kwargs)
