import subprocess as sp,time,xml.etree.ElementTree as ET,re,os
def adb(*args):
 return sp.check_output(['adb',*args],timeout=25)
def shot(name):
 open(name+'.png','wb').write(adb('exec-out','screencap','-p'))
def find(label,tap=False):
 for i in range(4):
  time.sleep(1)
  adb('shell','uiautomator','dump','/sdcard/ui.xml')
  tree=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
  for n in tree.iter('node'):
   if n.get('text','').startswith(label):
    if tap:
     a,b,c,d=map(int,re.findall(r'\d+',n.get('bounds')))
     adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
    print('OK',label,flush=True)
    return
  if label.startswith('Ubicación GPS'): adb('emu','geo','fix','-79.885','-2.178')
 shot('error')
 raise Exception((label,[n.get('text') for n in tree.iter('node') if n.get('text')]))
app='com.movitour.driver'
adb('install','old.apk')
adb('install','-r','android-driver/app/build/outputs/apk/debug/app-debug.apk')
adb('install','-t','android-driver/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')
for perm in ['COARSE','FINE']:adb('shell','pm','grant',app,'android.permission.ACCESS_'+perm+'_LOCATION')
adb('logcat','-c')
adb('shell','am','start','-W','-n',app+'/.MainActivity')
find('Bienvenido a Movitour')
shot('inicio')
adb('shell','am','force-stop',app)
adb('shell','am','instrument',app+'.test/com.movitour.driver.MapProbe')
time.sleep(6)
adb('emu','geo','fix','-79.886','-2.179')
find('Ubicación GPS')
time.sleep(6)
shot('mapa')
find('Menú',True)
find('Mis carreras')
shot('menu')
find('Mis carreras',True)
find('Programadas',True)
find('← Volver',True)
find('Carreras en línea')
find('Programadas',True)
adb('shell','input','keyevent','KEYCODE_BACK')
find('Ubicación GPS')
time.sleep(4)
shot('regreso')
assert b'FATAL EXCEPTION' not in adb('logcat','-b','crash','-d')
