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
for mode in ['enroll','first','second']:
 shell('am','force-stop',app)
 adb('logcat','-c')
 shell('am','instrument','-e','bio',mode,app+'.test/'+app+'.MapProbe')
 for k in range(28):
  time.sleep(1)
  log=adb('logcat','-d','-s','BioTest:I','AndroidRuntime:E')
  if any(v in log for v in ['SAVED','UNLOCKED','ERROR','FATAL EXCEPTION']): break
  if k==4:shot(mode)
  if k>=5 and mode!='enroll':
   adb('emu','finger','touch','1');time.sleep(.4);adb('emu','finger','remove')
 print(mode,log[-1700:],flush=True)
 assert ('SAVED' if mode=='enroll' else 'UNLOCKED '+mode) in log
