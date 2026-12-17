import json, urllib.request
import time
NAME='TEST MOLECULE '+str(int(time.time()))
from smoke import call, login, B
def ok(cond, msg):
    print(('PASS ' if cond else 'FAIL ') + msg)
adm=login('admin@technoboost.com','Admin@123')
stw=login('steward@technoboost.com','Demo@1234')
apr=login('approver@technoboost.com','Demo@1234')
vw=login('viewer@technoboost.com','Demo@1234')
ana=login('analyst@technoboost.com','Demo@1234')
# RBAC
s,_=call('GET','/settings',vw); ok(s==403, f'viewer blocked from settings ({s})')
s,_=call('GET','/records?size=1',vw); ok(s==403, f'viewer blocked from record explorer ({s})')
s,_=call('POST','/master-data/molecules',vw,{'values':{'name':'X'},'justification':'x'}); ok(s==403, f'viewer cannot request master change ({s})')
s,_=call('GET','/analytics/kpis',vw); ok(s==200, f'viewer can read dashboards ({s})')
# maker-checker on master data
s,d=call('POST','/master-data/molecules',stw,{'values':{'name':NAME,'therapeuticArea':'Test'},'justification':'Smoke test'})
ok(s==200, f'steward submits create ({s} {d.get("message")})'); rid=d['data']['approvalRequestId']
s,d=call('GET','/master-data/molecules?q='+NAME.replace(' ','%20'),stw); ok(d['data']['totalElements']==0, 'not applied before approval')
s,d=call('POST',f'/approvals/{rid}/decision',stw,{'approve':True,'password':'Demo@1234'}); ok(s==403, f'maker cannot approve own request ({s})')
s,d=call('POST',f'/approvals/{rid}/decision',apr,{'approve':True,'password':'wrong'}); ok(s==400, f'wrong e-signature password rejected ({s})')
s,d=call('POST',f'/approvals/{rid}/decision',apr,{'approve':True,'password':'Demo@1234','comment':'ok'}); ok(s==200, f'approver signs ({s} {d.get("message")})')
s,d=call('GET','/master-data/molecules?q='+NAME.replace(' ','%20'),stw); ok(d['data']['totalElements']==1, 'applied after approval')
mid=d['data']['content'][0]['id']; ver=d['data']['content'][0]['version']
s,d=call('PUT',f'/master-data/molecules/{mid}',stw,{'values':{'therapeuticArea':'Changed'},'version':ver,'justification':'update test'}); ok(s==200, f'update request ({s})')
rid2=d['data']['approvalRequestId']
s,d=call('POST',f'/approvals/{rid2}/decision',apr,{'approve':False,'password':'Demo@1234'}); ok(s==400, f'reject without reason refused ({s})')
s,d=call('POST',f'/approvals/{rid2}/decision',apr,{'approve':False,'password':'Demo@1234','comment':'not needed'}); ok(s==200, f'reject with reason ({s})')
s,d=call('GET',f'/master-data/molecules/{mid}',stw); ok(d['data']['therapeuticArea']=='Test', 'rejected change not applied'); ok(len(d['data']['history'])>=1, 'history recorded')
s,d=call('DELETE','/master-data/product-families/1',stw,{'justification':'x'}); ok(s==409, f'cannot delete family in use ({s})')
s,d=call('POST','/master-data/molecules',stw,{'values':{'name':'test molecule qb'},'justification':'dup'}); ok(s==400, f'duplicate name refused ({s})')
