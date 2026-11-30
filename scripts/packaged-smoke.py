#!/usr/bin/env python3
"""Explicitly synthetic credentials, localhost only. Never connects to Telegram."""
import hashlib,hmac,json,time,urllib.request,urllib.parse,urllib.error
from pathlib import Path
base='http://127.0.0.1:8088'
def call(path,body=None,token=None):
 headers={'Content-Type':'application/json'}
 if token:headers['Authorization']='Bearer '+token
 try:
  with urllib.request.urlopen(urllib.request.Request(base+path,data=json.dumps(body).encode() if body is not None else None,headers=headers),timeout=15) as response:return response.status,response.read()
 except urllib.error.HTTPError as error:return error.code,error.read()
assert call('/')[0]==200
assert call('/api/me')[0]==401
assert call('/__test/reset',{})[0] in (404,405)
fields={'auth_date':str(int(time.time())),'user':json.dumps({'id':1001,'first_name':'Synthetic'},separators=(',',':'))}
key=hmac.new(b'WebAppData',b'LOCAL_SYNTHETIC_TEST_TOKEN',hashlib.sha256).digest()
fields['hash']=hmac.new(key,'\n'.join(k+'='+fields[k] for k in sorted(fields)).encode(),hashlib.sha256).hexdigest()
login={'initData':urllib.parse.urlencode(fields)}
status,body=call('/api/auth',login);assert status==200,(status,body)
token=json.loads(body)['token'];status,body=call('/api/dashboard',token=token);assert status==200
stats=json.loads(body);assert stats['requests']==100,stats
status,body=call('/api/requests',token=token);assert status==200
request_id=json.loads(body)['items'][0]['id'];status,body=call('/api/requests/'+request_id,token=token);assert status==200
assert 'mashina kerak' in body.decode()
assert call('/api/auth',login)[0]==401
assert call('/api/logout',{},token)[0]==200
assert call('/api/me',token=token)[0]==401
report={'pass':True,'artifact':'production Docker image','staticHttp':200,'syntheticRequests':stats['requests'],'authSignature':True,'authReplayRejected':True,'logoutRevoked':True,'testEndpointAbsent':True,'network':'localhost only; both Telegram switches false'}
(Path(__file__).resolve().parents[1]/'reports/packaged-smoke.json').write_text(json.dumps(report,indent=2)+'\n');print('PACKAGED_SMOKE_PASS')
