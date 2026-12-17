import json, urllib.request
from smoke import call, login, B
def ok(cond, msg):
    print(('PASS ' if cond else 'FAIL ') + msg)
adm=login('admin@technoboost.com','Admin@123')
stw=login('steward@technoboost.com','Demo@1234')
apr=login('approver@technoboost.com','Demo@1234')
vw=login('viewer@technoboost.com','Demo@1234')
ana=login('analyst@technoboost.com','Demo@1234')
# exports
for p in ['/reports/portfolio/export','/master-data/skus/export','/records/export?clientOnly=true']:
    s,d=call('GET',p,ana,raw=True); ok(s==200 and d[:2]==b'PK', f'xlsx export {p} ({len(d)} bytes)')
s,d=call('GET','/reports/audit-history',ana); ok(s==404 or s==403, f'analyst cannot open audit report ({s})')
s,d=call('GET','/history?size=5',apr); ok(s==200 and d['data']['totalElements']>0, 'approver sees change history')
s,d=call('GET','/approvals?size=5',apr); ok(d['data']['totalElements']>=2, 'approval log')
# data scope
s,d=call('GET','/admin/users?size=50',adm); uid=[u for u in d['data']['content'] if u['email']=='viewer@technoboost.com'][0]['id']
s,d=call('PUT',f'/admin/access/users/{uid}/scope',adm,{'familyIds':[1]}); ok(s==200,'restrict viewer to ACARBOSE')
s,d=call('GET','/analytics/portfolio',vw); ok(s==200 and len(d['data'])==1, f'viewer sees {len(d["data"])} family')
s,d=call('GET','/analytics/kpis',vw); ok(abs(d['data']['marketSales']-8334438)<1, f"viewer KPIs scoped: {d['data']['marketSales']}")
s,d=call('POST','/ai/ask',vw,{'question':'How is HYDRO APAP doing?'}); ok(all('HYDRO' not in f['metric'] for f in d['data']['data']), 'AI respects scope')
call('PUT',f'/admin/access/users/{uid}/scope',adm,{'familyIds':[]})
