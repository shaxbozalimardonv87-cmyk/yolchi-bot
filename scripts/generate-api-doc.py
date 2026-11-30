#!/usr/bin/env python3
"""Generate the documented HTTP request contract. No runtime calls or credentials."""
import json
from pathlib import Path
root=Path(__file__).resolve().parents[1]
string={'type':'string'};integer={'type':'integer','format':'int64'};boolean={'type':'boolean'}
def obj(props,required=None):return {'type':'object','properties':props,'required':required if required is not None else list(props)}
def ref(name):return {'$ref':'#/components/schemas/'+name}
nullable_id={**integer,'nullable':True}
trip=obj({'origin':nullable_id,'destination':nullable_id,'passengers':{'type':'integer','minimum':1,'maximum':100,'nullable':True},'time':{**string,'nullable':True,'maxLength':100}},[])
schemas={
 'Login':obj({'initData':string}), 'Source':obj({'chatId':integer,'routeId':nullable_id,'accountId':integer},['chatId','accountId']),
 'Toggle':obj({'enabled':boolean}), 'Route':obj({'a':integer,'b':integer,'destination':integer}),
 'Destination':obj({'chatId':integer,'version':integer}), 'Region':obj({'name':string,'parentId':nullable_id,'aliases':string},['name']),
 'Review':obj({'revision':integer,'approve':boolean,'routeId':nullable_id,'trips':{'type':'array','maxItems':10,'nullable':True,'items':trip}},['revision','approve']),
 'Label':obj({'label':{'type':'string','enum':['CUSTOMER','DRIVER','SPAM','OTHER','CHECK_ROUTE']}}),
 'Team':obj({'userId':integer,'role':{'type':'string','enum':['SUPERADMIN','ADMIN','MODERATOR']},'active':boolean,'manageDestinations':boolean},['userId','role','active']),
 'Setting':obj({'value':string}), 'Resolve':obj({'action':{'type':'string','enum':['confirmed_sent','confirmed_seen','retry_confirmed_unsent','cancel']},'messageId':nullable_id,'version':integer},['action','version']),
 'Rules':obj({'name':string,'rules':obj({k:{'type':'array','minItems':1,'maxItems':100,'items':string} for k in ['customer','driver','cancel','advertisement','spam']})}),
 'RuleAdditions':obj({'rules':obj({k:{'type':'array','maxItems':200,'items':string} for k in ['customer','driver','cancel','advertisement','spam']},[])}),
 'Validation':obj({'examples':{'type':'array','minItems':12,'maxItems':500,'items':obj({'text':string,'expected':{'type':'string','enum':['CUSTOMER_REQUEST','DRIVER_OFFER','ADVERTISEMENT','SPAM','OTHER','UNCERTAIN']}})}}),
 'Error':obj({'error':string}),
 'Page':obj({'items':{'type':'array','items':{'type':'object','additionalProperties':True}},'offset':{'type':'integer'},'hasMore':boolean}),
}
paths={}
def op(path,method,summary,role='read',body=None,page=False):
 operation={'summary':summary,'description':'Required capability: '+role+'. Authorization is checked server-side on every request.','responses':{'200':{'description':'Success'},**{str(code):{'description':desc,'content':{'application/json':{'schema':ref('Error')}}} for code,desc in [(400,'Invalid input'),(401,'Missing or expired session'),(403,'Role denied'),(404,'Not found'),(409,'Duplicate or stale version'),(422,'Cannot perform operation'),(503,'Dependency not configured or unavailable')]}},'parameters':[]}
 if path=='/auth':operation['security']=[]
 for part in path.split('/'):
  if part.startswith('{'):
   name=part[1:-1];schema=string if name in ('key','kind') or path.startswith(('/requests/','/reviews/','/deliveries/')) else integer
   operation['parameters'].append({'name':name,'in':'path','required':True,'schema':schema})
 if page:
  operation['parameters'].append({'name':'offset','in':'query','schema':{'type':'integer','minimum':0,'default':0}});operation['responses']['200']['content']={'application/json':{'schema':ref('Page')}}
 if body:operation['requestBody']={'required':True,'content':{'application/json':{'schema':ref(body)}}}
 paths.setdefault(path,{})[method]=operation
op('/auth','post','Exchange signed Telegram initData for a 30-minute session','public','Login')
for name,role in [('me','read'),('dashboard','dashboard'),('userbot/status','super')]:op('/'+name,'get',name,role)
op('/telegram/groups','get','List Userbot group metadata without reading message history','admin')
op('/telegram/source-groups','get','List joined groups not already registered as sources, with optional search','admin')
paths['/telegram/source-groups']['get']['parameters'].append({'name':'q','in':'query','required':False,'schema':{'type':'string','default':'','maxLength':128}})
op('/telegram/picks/{kind}','get','Get the Telegram selection shared by the current operator','super for person; destinations for destination')
op('/logout','post','Revoke current session')
for name,role in [('sources','admin'),('routes','read'),('regions','read'),('requests','read'),('reviews','read'),('deliveries','admin'),('queues','admin'),('team','super'),('settings','destinations'),('rules','admin'),('accounts','super'),('alerts','super'),('audit','super')]:op('/'+name,'get','List '+name,role,page=True)
for path,method,role,schema in [('/sources','post','admin','Source'),('/sources/{id}/monitoring','post','admin','Toggle'),('/routes','post','destinations','Route'),('/routes/{id}/destination','put','destinations','Destination'),('/regions','post','admin','Region'),('/regions/{id}','put','admin','Region'),('/rules/add','post','admin','RuleAdditions'),('/reviews/{id}/decision','post','review','Review'),('/reviews/{id}/label','post','read','Label'),('/team','post','super; owner required to change a Super Admin','Team'),('/settings/{key}','put','destinations for fallback; super for rate limits','Setting'),('/deliveries/{id}/resolve','post','super','Resolve'),('/rules','post','super','Rules'),('/rules/{id}/validate','post','super','Validation')]:op(path,method,path,role,schema)
for path,role in [('/requests/{id}','read'),('/sources/{id}/periods','admin'),('/reviews/{id}/labels','read')]:op(path,'get',path,role)
for name in ['date','fromTime','toTime']:
 paths['/audit']['get']['parameters'].append({'name':name,'in':'query','schema':{'type':'string',**({'format':'date'} if name=='date' else {'pattern':'^[0-9]{2}:[0-9]{2}$'})}})
for name,edge in [('from','Inclusive start'),('to','Exclusive end')]:
 local_time='[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}'
 paths['/audit']['get']['parameters'].append({'name':name,'in':'query','description':edge+' in Asia/Tashkent. Provide both bounds together.'+(' Use now for the current server time.' if name=='to' else ''),'schema':{'type':'string','pattern':'^(' + local_time + ('|now' if name=='to' else '') + ')$'}})
paths['/deliveries']['get']['parameters'].append({'name':'deliveryState','in':'query','description':'REVIEW includes unknown, blocked-permission and failed deliveries.','schema':{'type':'string','enum':['REVIEW','UNKNOWN','FAILED']}})
op('/deliveries/{id}','get','Get outgoing text and original sources for any delivery state','admin')
op('/regions/{id}','delete','Delete an unused region','super')
for path in ['/rules/{id}/activate','/userbot/reconnect']:op(path,'post',path,'super')
doc={'openapi':'3.0.3','info':{'title':'Yolchi Bot Admin API','version':'0.1.0','description':'Internal single-team API. Telegram IDs are signed 64-bit values. Bearer token stays in browser memory. No production test-login endpoint. Source/destination verification uses Telegram only when explicitly enabled.'},'servers':[{'url':'/api'}],'security':[{'session':[]}],'paths':paths,'components':{'securitySchemes':{'session':{'type':'http','scheme':'bearer'}},'schemas':schemas}}
(root/'docs/openapi.json').write_text(json.dumps(doc,ensure_ascii=False,indent=2)+'\n')
print('Generated',len(paths),'paths')
