import subprocess as sp,time,xml.etree.ElementTree as ET,re
def adb(*args):
 return sp.check_output(['adb',*args],timeout=25).decode(errors='replace')
def shell(*args):return adb('shell',*args)
def ui():
 try:
  shell('uiautomator','dump','/sdcard/ui.xml')
  return list(ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml')).iter('node'))
 except Exception:return []
def shot(n):
 open('huella'+str(n)+'.png','wb').write(sp.check_output(['adb','exec-out','screencap','-p']))
time.sleep(10)
apk='android-driver/app/build/outputs/apk/'
adb('install',apk+'debug/app-debug.apk')
adb('install',apk+'androidTest/debug/app-debug-androidTest.apk')
shell('locksettings','set-pin','258047')
shell('am','start','-W','-a','android.settings.FINGERPRINT_ENROLL')
time.sleep(2)
pin=False
for i in range(18):
 ns=ui()
 labels=[n.get('text','') for n in ns if n.get('text','')]
 print(i,labels[:7],flush=True)
 shot(i)
 if any(n.get('password')=='true' or n.get('class')=='android.widget.EditText' for n in ns) and not pin:
  shell('input','text','258047');shell('input','keyevent','66');pin=True
 elif any('fingerprint added' in l.lower() or 'fingerprint enrolled' in l.lower() for l in labels):break
 else:
  button=next((n for n in ns if n.get('text','').lower() in ['more','i agree','agree','next','continue','got it','done','accept','get started','fingerprint','use fingerprint'] and n.get('enabled')=='true'),None)
  if button is not None:
   a,b,c,d=map(int,re.findall(r'\d+',button.get('bounds')))
   shell('input','tap',str((a+c)//2),str((b+d)//2))
   if button.get('text','').lower()=='done':break
  else:
   for _ in range(3):adb('emu','finger','touch','1');time.sleep(.3);adb('emu','finger','remove');time.sleep(.3)
   if i in (3,7,11):shell('input','swipe','500','1500','500','350','450')
 time.sleep(1)
shell('input','keyevent','3')
app='com.movitour.driver'
for mode in ['enroll']:
 shell('am','force-stop',app)
 adb('logcat','-c')
 shell('am','instrument','-e','bio',mode,app+'.test/'+app+'.MapProbe')
 for k in range(28):
  time.sleep(1)
  log=adb('logcat','-d','-s','BioTest:I','AndroidRuntime:E')
  if any(v in log for v in ['SAVED','UNLOCKED','ERROR','FATAL EXCEPTION']): break
  if k==3:shot(mode)
  if k>=8:
   adb('emu','finger','touch','1');time.sleep(.4);adb('emu','finger','remove')
 print(mode,log[-8000:],flush=True)
 assert ('SAVED' if mode=='enroll' else 'UNLOCKED '+mode) in log
import json,http.server,threading
n=0
profiles=0
dispatched=False
class Handler(http.server.BaseHTTPRequestHandler):
 def log_message(self,*a):pass
 def do_GET(self):self.do_POST()
 def do_POST(self):
  global n,profiles
  body=self.rfile.read(int(self.headers.get("Content-Length",0)))
  status=200
  data=[]
  if '/auth/v1/token' in self.path:
   assert 'grant_type=refresh_token' in self.path
   assert json.loads(body)['refresh_token']==('synthetic-driver-session' if n==0 else 'renewed'+str(n))
   n+=1
   data=dict(access_token='driver-test'+str(n),refresh_token='renewed'+str(n),expires_in=3600,token_type='bearer')
  elif self.path.startswith('/rest/v1/rpc/movitour_conductor'):
   assert self.headers['Authorization']=='Bearer driver-test'+str(n)
   profiles+=1
   data=dict(id='demo',vehiculos_asignados=[])
  elif self.path.startswith("/rest/v1/operaciones") and dispatched:
   from datetime import datetime, timezone
   stamp=datetime.now(timezone.utc).isoformat()
   data=[dict(id="RIDE-94",estado="asignada",origen="Punto alfa",destino="Punto beta",valor_conductor=9.0,fecha_servicio=stamp,creado_en=stamp,numero_servicio="SIM-094")]
  payload=json.dumps(data).encode()
  self.send_response(status)
  self.send_header('Content-Type','application/json')
  self.send_header('Content-Length',str(len(payload)))
  self.end_headers()
  self.wfile.write(payload)
server=http.server.ThreadingHTTPServer(('127.0.0.1',18355),Handler)
threading.Thread(target=server.serve_forever,daemon=True).start()
adb('reverse','tcp:18355','tcp:18355')
shell('pm','grant',app,'android.permission.POST_NOTIFICATIONS')
for i in (1,2):
 shell('am','force-stop',app)
 shell('am','start','-W','-n',app+'/.MainActivity')
 time.sleep(3)
 tapped=False
 for k in range(22):
  ns=ui()
  labels=[node.get('text') for node in ns if node.get('text')]
  print(i,k,labels[:9],flush=True)
  if 'Programadas' in labels and 'Disponibles' in labels:
   shot('carreras'+str(i))
   assert n==i and profiles>=i
   print('OK ingreso y carreras',i,flush=True)
   break
  button=next((node for node in ns if node.get('text') in (['Huella'] if not tapped else ['Ahora no','Después','Más tarde','Omitir'])),None)
  if button is not None:
   a,b,c,d=map(int,re.findall(r'\d+',button.get('bounds')))
   shell('input','tap',str((a+c)//2),str((b+d)//2));tapped=True
   time.sleep(2)
  elif tapped and n<i:
   adb('emu','finger','touch','1');time.sleep(.5);adb('emu','finger','remove')
  elif 'Avisos de carreras' in labels: shell('input','keyevent','4')
  time.sleep(1)
 else:
  shot('error')
  print(adb('logcat','-b','crash','-d')[-1500:])
  raise AssertionError((i,n,profiles))
def press(label):
 for _ in range(5):
  ns=ui()
  for node in ns:
   if node.get('text')==label or node.get('content-desc')==label:
    a,b,c,d=map(int,re.findall(r'\d+',node.get('bounds')))
    shell('input','tap',str((a+c)//2),str((b+d)//2))
    time.sleep(1)
    return
  if label=='Botón flotante': shell('input','swipe','280','1300','280','690','430')
  time.sleep(1)
 shot('error')
 raise AssertionError(label)
shell('appops','set',app,'SYSTEM_ALERT_WINDOW','allow')
press('Menú')
press('Botón flotante')
press('Activar')
shell('input','keyevent','3')
time.sleep(3)
shot('taxi')
w,h=map(int,re.findall(r'(\d+)x(\d+)',shell('wm','size'))[-1])
density=int(re.findall(r'\d+',shell('wm','density'))[-1])/160
x=w-int(28*density)
y=h//2
shell('input','swipe',str(x),str(y),str(w//2),str(y),'500')
time.sleep(1)
shot('movido')
shell('input','tap',str(w//2),str(y))
time.sleep(3)
shot('vuelta')
assert any(node.get('text')=='Disponibles' for node in ui())
print('OK taxi flotante',flush=True)
shell('input','keyevent','3')
time.sleep(3)
dispatched=True
for attempt in range(12):
 time.sleep(2)
 labels=[node.get('text') for node in ui() if node.get('text')]
 if 'Nueva carrera' in labels:
  print('Oferta',labels,flush=True)
  shot('alerta')
  assert 'Punto alfa' in labels and 'Punto beta' in labels
  print('OK oferta automática al minimizar',flush=True)
  break
else:
 shot('sinoferta')
 print(labels[:15])
 print(adb('logcat','-d','-s','ActivityTaskManager:W')[-900:])
 raise AssertionError('Sin apertura')
