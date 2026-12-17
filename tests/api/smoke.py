import json, sys, urllib.request, urllib.error
B='http://localhost:8080/api/v1'
def call(method, path, token=None, body=None, raw=False):
    req=urllib.request.Request(B+path, method=method, data=None if body is None else json.dumps(body).encode())
    req.add_header('Content-Type','application/json')
    if token: req.add_header('Authorization','Bearer '+token)
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            d=r.read(); return r.status, (d if raw else json.loads(d or b'{}'))
    except urllib.error.HTTPError as e:
        d=e.read()
        try: return e.code, json.loads(d)
        except Exception: return e.code, d[:300]
def login(email, pw):
    s,d=call('POST','/auth/login',body={'email':email,'password':pw})
    assert s==200, (s,d); return d['data']['accessToken']
if __name__=='__main__':
    t=login(sys.argv[1], sys.argv[2])
    for p in sys.argv[3:]:
        m,path=p.split(' ',1) if ' ' in p else ('GET',p)
        s,d=call(m,path,t,raw=False)
        print(s, path, (json.dumps(d) if not isinstance(d,bytes) else d.decode("utf-8","replace"))[:1500]); print()
