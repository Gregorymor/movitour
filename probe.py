import subprocess as sp,time,xml.etree.ElementTree as ET,re,os,struct
def adb(*args):
 return sp.check_output(['adb',*args],timeout=25)
def shot(name):
 open(name+'.png','wb').write(adb('exec-out','screencap','-p'))
scenario="inicio"
def find(label,tap=False,exact=False):
 for i in range(6):
  time.sleep(0.35)
  try:
   tree=ET.fromstring(adb('shell','rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null && cat /sdcard/ui.xml'))
  except (sp.CalledProcessError, sp.TimeoutExpired, ET.ParseError) as exc:
   if i==5: raise
   print('Retry UI inspection:',str(exc),flush=True)
   continue
  if any("Pixel Launcher isn't responding" in n.get('text','') for n in tree.iter('node')):
   wait=next(n for n in tree.iter('node') if n.get('text')=='Wait')
   a,b,c,d=map(int,re.findall(r'\d+',wait.get('bounds')))
   adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
   time.sleep(2)
   continue
  parent={child:node for node in tree.iter() for child in node}
  for n in tree.iter('node'):
   if (n.get('text','')==label if exact else n.get('text','').startswith(label)) or n.get('content-desc','')==label:
    if tap:
     target=n
     while target.get('clickable')!='true':
      target=parent.get(target)
      if target is None or target.tag!='node': break
     if target is None or target.tag!='node' or target.get('enabled')!='true': continue
     a,b,c,d=map(int,re.findall(r'\d+',target.get('bounds')))
     if not a<c or not b<d: continue
     x,y=str((a+c)//2),str((b+d)//2)
     adb('shell','input','swipe',x,y,x,y,'95')
    print('OK',label,flush=True)
    return tuple(map(int,re.findall(r'\d+',n.get('bounds'))))

 shot('error-'+scenario)
 raise Exception((label,[n.get('text') for n in tree.iter('node') if n.get('text')]))
app='com.movitour.driver'

def fresh_ui():
 for attempt in range(4):
  try:
   data=adb('shell','rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml >/dev/null && cat /sdcard/ui.xml')
   ET.fromstring(data)
   return data
  except (sp.CalledProcessError, sp.TimeoutExpired, ET.ParseError):
   if attempt==3: raise
   time.sleep(0.6)

def find_scrolled(label,tap=False,exact=True):
 width,height=map(int,re.findall(r'(\d+)x(\d+)',adb('shell','wm','size').decode())[-1])
 for attempt in range(6):
  tree=ET.fromstring(fresh_ui())
  choices=[n for n in tree.iter('node') if (n.get('text','')==label if exact else n.get('text','').startswith(label)) or n.get('content-desc','')==label]
  if any((int(re.findall(r'\d+',n.get('bounds'))[3])-int(re.findall(r'\d+',n.get('bounds'))[1]))>20 for n in choices):
   return find(label,tap,exact)
  adb('shell','input','swipe',str(width*22//100),str(height*75//100),str(width*22//100),str(height*41//100),'500')
  time.sleep(0.7)
 raise AssertionError(('Scrollable content not found',label))

def field_snapshot(tag):
 ui=ET.fromstring(adb('shell','uiautomator dump /sdcard/ui.xml >/dev/null && cat /sdcard/ui.xml'))
 tagged=[n for n in ui.iter('node') if n.get('resource-id','').rsplit('/',1)[-1]==tag]
 editors=[]
 for n in tagged:
  editors.extend(c for c in n.iter('node') if c.get('class')=='android.widget.EditText')
 assert len(editors)<=1, ('Ambiguous editable field',tag)
 return editors[0] if editors else None

def set_exact_field(tag,label,expected,scroll=False):
 # Scroll to the actual editable field, not the clipped accessibility label.
 width,height=map(int,re.findall(r'(\d+)x(\d+)',adb('shell','wm','size').decode())[-1])
 for attempt in range(6):
  field=field_snapshot(tag)
  if field is not None:
   if field.get('focused')=='true':
    break
   a,b,c,d=map(int,re.findall(r'\d+',field.get('bounds')))
   print('field',tag,'bounds',(a,b,c,d),'focused',field.get('focused'),flush=True)
   if a<c and d-b>=60 and 0<b<d<height*0.84:
    adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
    time.sleep(1)
    focused=field_snapshot(tag)
    if focused is not None and focused.get('focused')=='true':
     break
  assert scroll, ('Field not visible or not focused',tag)
  ui=ET.fromstring(adb('shell','uiautomator dump /sdcard/ui.xml >/dev/null && cat /sdcard/ui.xml'))
  scrollables=[n.get('bounds') for n in ui.iter('node') if n.get('scrollable')=='true']
  print('scroll candidates',scrollables,flush=True)
  # Gesture inside the dialog content near its left edge; avoid text editors and the persistent footer.
  if scrollables:
   rects=[tuple(map(int,re.findall(r'\d+',bounds))) for bounds in scrollables if bounds]
   a,b,c,d=max(rects,key=lambda r:(r[2]-r[0])*(r[3]-r[1]))
   x=a+max(12,(c-a)//10)
   y1=b+(d-b)*4//5
   y2=b+(d-b)//3
  else:
   x=width*19//100; y1=height*74//100; y2=height*43//100
  adb('shell','input','swipe',str(x),str(y1),str(x),str(y2),'600')
  time.sleep(1.0)
 else:
  shot('error-'+scenario+'-'+tag)
  print(adb('exec-out','cat','/sdcard/ui.xml').decode(errors='replace'),flush=True)
  raise AssertionError(('Could not focus actual field',tag))
 def current():
  node=field_snapshot(tag)
  assert node is not None and node.get('focused')=='true',('Focus left editable field',tag)
  actual=node.get('text','')
  return '' if actual==label else actual
 actual=current()
 # Reset only this verified input if it contains an initial value.
 if actual and actual!=expected:
  adb('shell','input','keyevent','KEYCODE_MOVE_END')
  for _ in range(len(actual)): adb('shell','input','keyevent','KEYCODE_DEL')
  time.sleep(1)
  assert current()=='', ('Failed to clear actual editable field',tag)
 # Never send the same suffix twice: Compose accessibility may lag several seconds
 # behind real IME delivery on a loaded emulator. Wait for confirmed advancement and
 # a settled prefix before sending only the remaining suffix.
 for attempt in range(5):
  before=current()
  if before==expected: break
  assert expected.startswith(before),('Unexpected value',tag,before)
  adb('shell','input','keyevent','KEYCODE_MOVE_END')
  adb('shell','input','text',expected[len(before):].replace(' ','%s'))
  last=before
  stable=0
  for poll in range(9):
   time.sleep(1.5)
   actual=current()
   assert expected.startswith(actual),('Unexpected value',tag,actual)
   if actual==expected: break
   stable=stable+1 if actual==last else 0
   last=actual
   if len(actual)>len(before) and stable>=3: break
  assert len(actual)>len(before),('Input not acknowledged; refusing to resend',tag,actual)
  if actual==expected: break
 assert current()==expected,('Editable field input incomplete',tag,current())
 print('OK exact value in',tag,flush=True)
def assert_no_driver_crash():
 # Android system processes share this buffer. Clear it at test start and
 # fail on this app/test process; also print the buffer on any test failure.
 crash=adb('logcat','-b','crash','-d').decode(errors='replace')
 if re.search(r'Process:\s+com\.movitour\.driver(?:\.test|:[^,\s]+)?(?:,|\s)',crash):
  raise AssertionError(crash)
time.sleep(12)
adb('install','old.apk')
adb('install','-r','android-driver/app/build/outputs/apk/debug/app-debug.apk')
adb('install','-t','android-driver/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')
for perm in ['COARSE','FINE']:adb('shell','pm','grant',app,'android.permission.ACCESS_'+perm+'_LOCATION')
# Do not interrupt the app test with ANR dialogs from unrelated background processes.
# The kernel/Android still records crashes and the driver app remains under assertion.
adb('shell','settings','put','secure','anr_show_background','0')
adb('logcat','-c')
adb('shell','am','start','-W','-n',app+'/.MainActivity')
find('Bienvenido a Movitour')
shot('inicio')
def test_driver_safety():
 # Use the actual driver drawer with a synthetic dialer; never launch/call 911.
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument',app+'.test/com.movitour.driver.MapProbe')
 find('Menú',True)
 size=adb('shell','wm','size').decode()
 width,height=map(int,re.findall(r'(\d+)x(\d+)',size)[-1])
 adb('shell','input','swipe',str(width//4),str(height*65//100),str(width//4),str(height*35//100),'350')
 # The swipe can already open Seguridad on some input drivers; validate the same dialog before tapping again.
 ui=adb('shell','uiautomator dump /sdcard/ui.xml >/dev/null && cat /sdcard/ui.xml').decode()
 if 'Seguridad y emergencias' not in ui:find('Seguridad',True)
 find('Seguridad y emergencias')
 shot('seguridad-viper')
 find('Llamar al 911',True)
 find('No se pudo abrir el teléfono')
 assert b'ECU 911 dialer intent intercepted; no call' in adb('logcat','-d','-s','MapProbe:I')
 find('Avisar a la flota',True)
 find('No enviar',True)
 assert b'synthetic fleet alert confirmed' not in adb('logcat','-d','-s','MapProbe:I')
 find('Avisar a la flota',True)
 find('Confirmar aviso',True)
 find('Aviso publicado')
 assert b'synthetic fleet alert confirmed; no network call' in adb('logcat','-d','-s','MapProbe:I')
 shot('seguridad-aviso-flota')
 find('Avisar a Despacho',True)
 find('Sin conversaciones disponibles')
 assert b'Seguridad y emergencias' not in adb('exec-out','cat','/sdcard/ui.xml')
 assert_no_driver_crash()
def test_offer_and_checkout():
 # Test the real offer UI against fictional assignments without making any API calls.
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','offers','yes',app+'.test/com.movitour.driver.MapProbe')
 find('Nueva carrera')
 assert b'TEST-001' in adb('exec-out','cat','/sdcard/ui.xml')
 first_offer=adb('exec-out','cat','/sdcard/ui.xml').decode()
 assert '0900000000' not in first_offer and 'Pasajero Ejemplo' not in first_offer
 for expected in ['Origen','Destino','Parque Centenario','Malecón 2000','TU TARIFA','$8.00','Forma de pago · Efectivo']:
  assert expected in first_offer,expected
 def top(text):
  labels=[(n.get('text',''),n.get('bounds','')) for n in ET.fromstring(first_offer).iter('node') if n.get('text')]
  matches=[bounds for label,bounds in labels if label==text or label.startswith(text+' · ')]
  assert len(matches)==1,(text,labels)
  return int(re.findall(r'\d+',matches[0])[1])
 assert top('TU TARIFA') < top('$8.00') < top('Origen') < top('Destino')
 print('OK primer aviso destaca precio del conductor antes de A/B y protege datos de contacto',flush=True)
 assert b'pickup distance checks passed' in adb('logcat','-d','-s','MapProbe:I')
 assert b'official tone eight repeats packaged' in adb('logcat','-d','-s','MapProbe:I')
 find('Responde en')
 adb('shell','input','tap','2','2')
 adb('shell','input','keyevent','KEYCODE_BACK')
 find('Responde en')
 assert b'mock accepted' not in adb('logcat','-d','-s','MapProbe:I')
 print('OK tocar fuera o usar Atrás no cierra ni acepta la oferta',flush=True)
 shot('aviso-carrera')
 find('Rechazar',True)
 find('Nueva carrera')
 assert b'Carreras para aceptar' not in adb('exec-out','cat','/sdcard/ui.xml'), 'Rechazar no abre otra pantalla'
 assert b'TEST-002' in adb('exec-out','cat','/sdcard/ui.xml')
 find('Responde en')
 offer_screen=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 minutes={n.get('text'):tuple(map(int,re.findall(r'\d+',n.get('bounds'))))
          for n in offer_screen.iter('node') if re.fullmatch(r'\d+',n.get('text',''))}
 assert set(minutes)=={'10','15','20'},minutes
 assert len({(b[1],b[3]) for b in minutes.values()})==1,minutes
 first_countdown=next(int(re.search(r'\d+',n.get('text')).group()) for n in offer_screen.iter('node') if n.get('text','').startswith('Responde en'))
 assert 0 < first_countdown <= 60,first_countdown
 time.sleep(2)
 find('Responde en')
 assert b'TEST-002' in adb('exec-out','cat','/sdcard/ui.xml')
 offer_screen=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 remaining=next(int(re.search(r'\d+',n.get('text')).group()) for n in offer_screen.iter('node') if n.get('text','').startswith('Responde en'))
 assert 1 <= remaining < first_countdown,remaining
 shot('aviso-una-fila')
 time.sleep(remaining + 2)
 find('Disponibles',True)
 find('TEST-002')
 find('En espera',True)
 find_scrolled('TEST-001')
 find_scrolled('Ubicación GPS')
 find_scrolled('Referencia: Puerta azul')
 find_scrolled('Avenida de prueba')
 find_scrolled('Referencia: Entrada lateral')
 assert b'maps.example/pickup' not in adb('exec-out','cat','/sdcard/ui.xml')
 assert b'mock accepted' not in adb('logcat','-d','-s','MapProbe:I'), 'Dismissed offers must not write'
 find('Cerrar',True)
 adb('shell','input','keyevent','KEYCODE_HOME')
 adb('shell','am','start','-W','-n',app+'/.MainActivity')
 find('Disponibles')
 assert b'Nueva carrera' not in adb('exec-out','cat','/sdcard/ui.xml'), 'El aviso no debe reaparecer'
 print('OK el rechazo y el vencimiento conservan ambas carreras disponibles',flush=True)
 
 # Find the exact action by its accessibility description, not a possibly overlapping label.
 find('Solicitudes de viaje',exact=True)
 find_scrolled('Abrir solicitud TEST-001',True,exact=True)
 find('Solicitud de viaje',exact=True)
 find('TEST-001',exact=True)
 find('Referencia: Puerta azul',exact=True)
 assert_no_map()
 find_scrolled('Minutos para llegar al origen')
 find_scrolled('10',True)
 find('Aceptar carrera',True)
 find('Carrera confirmada')
 find('Tu tarifa: $8.00',exact=True)
 find('Pasajero Ejemplo')
 # Passenger number is intentionally private on the confirmation screen.
 assert b'0900000000' not in adb('exec-out','cat','/sdcard/ui.xml'), 'No mostrar el teléfono del pasajero'
 find('Llamar al pasajero')
 find('Escribir al cliente')
 find('Parque Centenario')
 find('Referencia: Puerta de prueba')
 find('GPS Origen',True,exact=True)
 find('Ruta en Viper')
 assert b'com.movitour.driver' in adb('shell','dumpsys','activity','activities')
 shot('ruta-interna-viper')
 find('Volver a detalles',True,exact=True)
 find('Llamar al pasajero')
 print('OK el punto se abre dentro de Viper y vuelve a detalles',flush=True)
 shot('pasajero-carrera-confirmada')
 try:
  find('Referencia: Entrada de prueba')
 except Exception:
  adb('shell','input','swipe','500','1590','500','790','450')
  find('Referencia: Entrada de prueba')
 find('GPS Destino')
 shot('ruta-carrera-confirmada')
 find('Continuar carrera',True)
 heading=find('EN CAMINO',exact=True)
 # Temporarily shorten the idle timeout on the emulator, never on user devices.
 old_timeout=adb('shell','settings','get','system','screen_off_timeout').decode().strip()
 old_stay=adb('shell','settings','get','global','stay_on_while_plugged_in').decode().strip()
 try:
  adb('shell','settings','put','global','stay_on_while_plugged_in','0')
  adb('shell','settings','put','system','screen_off_timeout','5000')
  time.sleep(8)
  power=adb('shell','dumpsys','power').decode()
  assert 'mWakefulness=Awake' in power, 'An accepted trip must prevent automatic screen sleep'
  find('EN CAMINO',exact=True)
 finally:
  if old_timeout.isdigit(): adb('shell','settings','put','system','screen_off_timeout',old_timeout)
  else: adb('shell','settings','delete','system','screen_off_timeout')
  if old_stay.isdigit(): adb('shell','settings','put','global','stay_on_while_plugged_in',old_stay)
  else: adb('shell','settings','delete','global','stay_on_while_plugged_in')
 print('OK pantalla despierta durante carrera aceptada',flush=True)
 boarding_button=find('A bordo')
 find('Centrar en mi ubicación',exact=True)
 map_lines=[line for line in adb('logcat','-d','-s','MapProbe:I').decode().splitlines() if 'mapBounds ' in line]
 assert map_lines, 'Accepted trip must create a GPS map'
 if map_lines:
  map_top,map_bottom=map(int,map_lines[-1].split('mapBounds ')[1].split())
  assert heading[1] < map_top < map_bottom <= boarding_button[1], (heading,map_top,map_bottom,boarding_button)
 assert find('En Línea')[3] <= heading[1] < boarding_button[1]
 assert abs(find('En espera')[1]-boarding_button[1]) < 10
 details=find('Detalles de la carrera',exact=True)
 assert details[0]>boarding_button[0] and abs((details[1]+details[3])-(boarding_button[1]+boarding_button[3]))<35, (details,boarding_button)
 find('Detalles de la carrera',True,exact=True)
 find('Carrera confirmada')
 find('TEST-001',exact=True)
 find('Tu tarifa: $8.00',exact=True)
 call=find('Llamar al pasajero',exact=True)
 write=find('Escribir al cliente',exact=True)
 assert call[2] <= write[0] and call[1] < write[3] and write[1] < call[3], (call,write)
 shot('contacto-cliente-whatsapp')
 find('Escribir al cliente',True,exact=True)
 find('No se pudo abrir WhatsApp. Puedes llamar al pasajero.',exact=True)
 print('OK acciones de llamada y WhatsApp en Carrera confirmada sin enviar mensajes',flush=True)
 find('Continuar carrera',True,exact=True)
 adb('shell','uiautomator','dump','/sdcard/ui.xml')
 active_xml=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 active_labels={n.get('text') for n in active_xml.iter('node')}
 assert not {'Aceptar','Rechazar','Disponibles'} & active_labels, active_labels
 assert not any((label or '').startswith('TEST-001') for label in active_labels)
 shot('carrera-activa-mapa-despues-aceptar')
 # The mock confirms ETA is exactly 10; the transient success caption can be missed.
 assert adb('logcat','-d','-s','MapProbe:I').count(b'mock accepted TEST-001')==1
 assert_no_driver_crash()
 assert b'TEST-ANTERIOR' not in adb('exec-out','cat','/sdcard/ui.xml')
 find('En espera',True)
 def wait_seconds():
  find('EN ESPERA ·')
  labels=[n.get('text','') for n in ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml')).iter('node')]
  samples=[re.search(r'EN ESPERA · (\d+):([0-5]\d)',text) for text in labels]
  timestamps=[60*int(m.group(1))+int(m.group(2)) for m in samples if m]
  assert len(timestamps)==1,labels
  return timestamps[0]
 before=wait_seconds()
 time.sleep(2)
 after=wait_seconds()
 assert after>before,('El contador de espera debe avanzar',before,after)
 def check_active_button(label):
  left,top,right,bottom=find(label,exact=True)
  raw=adb('exec-out','screencap')
  width,height,pixel_format=struct.unpack_from('<III',raw)
  offset=len(raw)-width*height*4
  assert pixel_format in (1,2) and offset in (12,16), (width,height,pixel_format,offset)
  samples=[]
  for y in range(max(0,(top+bottom)//2-4),min(height,(top+bottom)//2+5)):
   for x in list(range(left-10,left+12))+list(range(right-12,right+10)):
    if 0<=x<width:
     start=offset+(y*width+x)*4
     samples.append(raw[start:start+3])
  assert bytes((17,42,73)) in samples, (label,left,top,right,bottom,samples[:6])
 check_active_button('✓ En espera')
 shot('carrera-en-espera')
 find('A bordo',True)
 find('Confirmar abordaje')
 def tap_exact(label, choose_last=False):
  adb('shell','uiautomator','dump','/sdcard/ui.xml')
  x=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
  matches=[n for n in x.iter('node') if n.get('text')==label]
  assert matches and (choose_last or len(matches)==1),label
  match=max(matches,key=lambda n: int(re.findall(r'\d+',n.get('bounds'))[1])) if choose_last else matches[0]
  a,b,c,d=map(int,re.findall(r'\d+',match.get('bounds')))
  adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
 tap_exact('Confirmar')
 find('A BORDO',exact=True)
 check_active_button('✓ A bordo')
 shot('carrera-abordado')
 assert 'Anular mi asignación' not in adb('exec-out','cat','/sdcard/ui.xml').decode(), 'No liberar con pasajero a bordo'
 print('OK el pasajero a bordo bloquea la liberación unilateral',flush=True)
 find('+ Direcciones',True,exact=True)
 find('Nueva dirección o parada')
 set_exact_field('extra_stop','Nueva dirección o parada','Parada de prueba')
 find('Agregar dirección',True,exact=True)
 find('+ Direcciones (1)',exact=True)
 find('Espera',True,exact=True)
 find('Reanudar viaje',True,exact=True)
 find('Espera',True,exact=True)
 find('Reanudar viaje',True,exact=True)
 find('Espera',exact=True)
 adb('shell','run-as',app,'touch','files/test-poll-unavailable')
 time.sleep(5)
 find('✓ A bordo',exact=True)
 state=adb('exec-out','cat','/sdcard/ui.xml').decode()
 assert 'Reintentar consulta' not in state and 'No pudimos consultar' not in state
 find('Terminar carrera',True)
 print('OK sincronización fallida no tapa la vista ni bloquea el cierre verificado',flush=True)
 find('Confirmar fin de la carrera')
 passenger=find('Pasajero ·')
 service=find('Servicio ·')
 tariff=find('Tu tarifa asignada')
 assert passenger[1]<service[1]<tariff[1],(passenger,service,tariff)
 find_scrolled('ORIGEN')
 find_scrolled('DESTINO ASIGNADO')
 shot('fin-viaje-ordenado')
 tap_exact('Cobrar')
 find('TARIFA A COBRAR')
 amount_bounds=find('$5.50',exact=True)
 method_bounds=find('FORMA DE PAGO',exact=True)
 label_bounds=find('TU TARIFA',exact=True)
 fare_bounds=find('$8.00',exact=True)
 assert method_bounds[1]<label_bounds[1]<fare_bounds[1], (method_bounds,label_bounds,fare_bounds)
 assert fare_bounds[3]-fare_bounds[1]>label_bounds[3]-label_bounds[1],(label_bounds,fare_bounds)
 assert amount_bounds[1]<method_bounds[1],(amount_bounds,method_bounds)
 print('OK recuadro de cobro y forma de pago, tarifa conductor distinta conservada',flush=True)
 find('Confirmo que recibí el pago')
 # Checkbox and its label are separate semantics nodes in this Compose row.
 adb('shell','uiautomator','dump','/sdcard/ui.xml')
 page=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 checks=[n for n in page.iter('node') if n.get('checkable')=='true' and n.get('class')=='android.widget.CheckBox']
 assert len(checks)==1,[(n.get('class'), n.get('text')) for n in page.iter('node')]
 a,b,c,d=map(int,re.findall(r'\d+',checks[0].get('bounds')))
 adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
 find('4 estrellas',True,exact=True)
 find('4 estrellas',exact=True)
 rating_ui=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 assert len([n for n in rating_ui.iter('node') if 'estrellas' in n.get('content-desc','') or n.get('content-desc')=='1 estrella'])==5
 shot('calificacion-estrellas')
 adb('shell','settings','put','secure','show_ime_with_hard_keyboard','1')
 try:
  set_exact_field('checkout_wait','Tiempo de espera (minutos)','7',scroll=True)
  # Same keyboard Next interaction available to the driver; fallback to tapping the actual field
  # if an emulated hardware Enter does not dispatch the software IME action.
  adb('shell','input','keyevent','KEYCODE_ENTER')
  time.sleep(1.0)
  note_field=field_snapshot('checkout_comment')
  if note_field is None or note_field.get('focused')!='true':
   adb('shell','input','keyevent','KEYCODE_BACK')
  else:
   print('OK keyboard Next focused comment',flush=True)
  set_exact_field('checkout_comment','Comentario o novedades','Prueba de cierre',scroll=True)
  find('Dictar comentario')
  find('Prueba de cierre',exact=True)
  adb('shell','input','keyevent','KEYCODE_BACK')
  time.sleep(1.5)
  shot('cobro-espera-novedad')
 finally:
  adb('shell','settings','delete','secure','show_ime_with_hard_keyboard')
 find('Cobrar y terminar',exact=True)
 tap_exact('Cobrar y terminar', choose_last=True)
 for _ in range(30):
  if b'mock closed TEST-001' in adb('logcat','-d','-s','MapProbe:I'):break
  time.sleep(.3)
 assert adb('logcat','-d','-s','MapProbe:I').count(b'mock closed TEST-001 with wait and comment')==1
 adb('shell','run-as',app,'rm','-f','files/test-poll-unavailable')
 print('OK cierre confirmado por servidor pese al fallo de la lista',flush=True)
 find('Disponibles')
 assert_no_map()
 assert not any('En destino' == (n.get('text') or '') for n in ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml')).iter('node'))
 assert b'TEST-ANTERIOR' not in adb('exec-out','cat','/sdcard/ui.xml')
 print('OK progreso del conductor y pantalla En Línea sin registros anteriores',flush=True)
 find('Disponibles',True)
 find('En espera',True)
 find('Tus carreras por cerrar (2)')
 find('Retomar TEST-CIERRE-1',True)
 find('EN CAMINO',exact=True)
 find('Detalles de la carrera',True,exact=True)
 find('Carrera confirmada')
 find('TEST-CIERRE-1',exact=True)
 find('Tu tarifa: Por confirmar',exact=True)
 find('Continuar carrera',True,exact=True)
 assert adb('logcat','-d','-s','MapProbe:I').count(b'mock accepted')==1
 print('OK carreras antiguas aceptadas se pueden retomar sin aceptarlas otra vez',flush=True)
 adb('shell','pm','grant',app,'android.permission.POST_NOTIFICATIONS')
 adb('shell','input','keyevent','KEYCODE_HOME')
 adb('shell','run-as',app,'touch','files/test-alert')
 time.sleep(3)
 notifications=adb('shell','dumpsys','notification','--noredact')
 assert b'Nueva carrera de Movitour' in notifications
 assert b'dispatch_ride_alert_v5' in notifications
 assert b'Ver oferta' in notifications
 assert 'OK abrir la notificación no la cancela automáticamente' in adb('logcat','-d','-s','MapProbe:I').decode()
 adb('shell','cmd','statusbar','expand-notifications')
 time.sleep(2)
 shot('aviso-segundo-plano')
 # The notification shade belongs to Android, not to the app; close it before the next suite.
 adb('shell','cmd','statusbar','collapse')

def test_compact_controls():
 # Exercise the production map controls on a short phone viewport.
 adb('shell','am','force-stop',app)
 adb('shell','wm','size','720x1280')
 adb('shell','wm','density','320')
 adb('shell','settings','put','system','font_scale','1.20')
 try:
  adb('shell','am','instrument',app+'.test/com.movitour.driver.MapProbe')
  find('En Línea')
  for label in ['Aceptar','Rechazar','Disponibles']:
   bounds=find(label)
   assert bounds[1]<bounds[3] and bounds[3]<=1280,(label,bounds)
  shot('controles-compactos')
  adb('shell','am','force-stop',app)
  adb('shell','wm','size','640x1280')
  adb('shell','settings','put','system','font_scale','1.30')
  adb('shell','am','instrument','-e','compactActive','yes',app+'.test/com.movitour.driver.MapProbe')
  positions={label:find(label,exact=label!='+ Direcciones') for label in
      ['✓ A bordo','Terminar carrera','Detalles de la carrera','+ Direcciones','Espera']}
  assert 'Anular mi asignación' not in adb('exec-out','cat','/sdcard/ui.xml').decode()
  for label,(l,t,r,b) in positions.items():
   assert 0<l<r<640 and 0<t<b<1280,(label,l,t,r,b)
  assert positions['Detalles de la carrera'][1]>positions['✓ A bordo'][1],positions
  shot('botonera-activa-adaptable')
  print('OK botonera activa completa a 320 dp y fuente ampliada',flush=True)
 finally:
  adb('shell','am','force-stop',app)
  adb('shell','wm','size','reset')
  adb('shell','wm','density','reset')
  adb('shell','settings','put','system','font_scale','1.0')

def assert_no_map():
 xml=fresh_ui()
 assert all(x not in xml for x in [b"Mapa de solicitud", b"Mapa pendiente de puntos GPS", b"Centrar en mi ubicaci", b"Acercar mapa", b"Alejar mapa", b"Ajustes GPS"]), xml[:1000]

def test_map_and_navigation():
 adb('shell','cmd','statusbar','collapse')
 adb('shell','am','force-stop',app)
 adb('shell','run-as',app,'rm','-f','files/qa-active-map')
 adb('shell','am','instrument',app+'.test/com.movitour.driver.MapProbe')
 time.sleep(6)
 find('Solicitudes de viaje')
 find('Conductor · Unidad 105',exact=True)
 find('No hay carreras disponibles por ahora.',exact=True)
 find('Última consulta de asignaciones')
 find('Actualizar carreras',True,exact=True)
 find('No hay carreras disponibles por ahora.',exact=True)
 assert_no_map()
 shot('en-linea-en-espera')
 adb('shell','run-as',app,'touch','files/qa-active-map')
 find('EN CAMINO',exact=True)
 def verify_point(lat,lon,name):
  for i in range(8):
   if i%2==0:adb('emu','geo','fix',str(lon),str(lat))
   time.sleep(2)
   lines=adb('logcat','-d','-s','MapProbe:I').decode().splitlines()
   lines=[x for x in lines if 'coords ' in x]
   if not lines:continue
   x,y,a,b,z=map(float,lines[-1].split('coords ')[1].split())
   print('Simulated GPS',x,y,a,b,z,flush=True)
   if abs(x-lat)<0.0001 and abs(y-lon)<0.0001 and abs(a-lat)<0.00001 and abs(b-lon)<0.00001 and z>=17.9:
    time.sleep(4)
    shot(name)
    return
  shot('error')
  raise ValueError('Map center or marker did not match GPS')
 verify_point(-2.179,-79.886,'mapa')
 verify_point(-2.186,-79.891,'movimiento')
 find('Orientar al norte',exact=True)
 for requested, bearing in [('Orientar al norte', 0.0), ('Orientar al sur', 180.0)]:
  find(requested,True,exact=True)
  for _ in range(6):
   time.sleep(1)
   rows=[l for l in adb('logcat','-d','-s','MapProbe:I').decode().splitlines() if 'orientation ' in l]
   if rows:
    angle, lat, lon=map(float,rows[-1].split('orientation ')[1].split())
    if abs(angle-bearing)<0.1 and abs(lat+2.186)<0.00001 and abs(lon+79.891)<0.00001:
     break
  else:
   raise AssertionError(f'La brújula no giró a {bearing} o desplazó el marcador')
 find('Seguir rumbo',True,exact=True)
 find('Orientar al norte',exact=True)
 adb('shell','run-as',app,'touch','files/test-camera-course')
 for _ in range(8):
  time.sleep(1)
  if b'synthetic camera follows course south and east without displacing marker' in adb('logcat','-d','-s','MapProbe:I'):break
 else:raise AssertionError('Camera did not follow both synthetic headings')
 print('OK sigue rumbo sur y este y permite norte/sur sin desplazar el GPS',flush=True)
 def fixed_bounds():
  lines=adb('logcat','-d','-s','MapProbe:I').decode().splitlines()
  top,bottom=map(int,[l for l in lines if 'mapBounds ' in l][-1].split('mapBounds ')[1].split())
  tab=find('En Línea')
  footer=find('Detalles de la carrera')
  assert 0 < tab[3] <= top < bottom <= footer[1],(tab,top,bottom,footer)
  return top,bottom
 map_bounds=fixed_bounds()
 current_tree=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 labels={n.get('text','') for n in current_tree.iter('node')}
 assert not any(x.startswith(('Ubicación GPS','Actualizando señal GPS','Esperando GPS','Ubicación compartida con Despacho')) for x in labels),labels
 assert 'Desactivar GPS' not in labels and 'Activar GPS' not in labels
 print('OK GPS automático sin botón de activación',flush=True)
 descriptions={n.get('content-desc','') for n in current_tree.iter('node')}
 assert {'Centrar en mi ubicación','Acercar mapa','Alejar mapa'} <= descriptions,descriptions
 assert 'Ubicación' not in labels
 assert 'Volver' not in labels,labels
 print('OK En Línea no muestra Volver',flush=True)
 print('OK controles de mapa compactos, sin rótulo Ubicación',flush=True)
 size=adb('shell','wm','size').decode()
 w,h=map(int,re.findall(r'(\d+)x(\d+)',size)[-1])
 assert map_bounds[1]-map_bounds[0]>=h*0.40,(map_bounds,h)
 print('OK mapa de carrera confirmada conserva su marco',flush=True)
 adb('shell','run-as',app,'rm','-f','files/qa-active-map')
 find('Disponibles')
 assert_no_map()
 def validate_responsive_controls(rects, max_rows=2):
  assert all(0<=a<c<=w and 0<=b<d<=h for a,b,c,d in rects),rects
  rows=[]
  for rect in sorted(rects,key=lambda x:(x[1],x[0])):
   row=next((r for r in rows if abs(r[0][1]-rect[1])<25),None)
   if row is None: rows.append([rect])
   else: row.append(rect)
  assert 1<=len(rows)<=max_rows,rects
  for row in rows:
   ordered=sorted(row,key=lambda x:x[0])
   assert all(a[2]<=b[0] for a,b in zip(ordered,ordered[1:])),ordered
  for above,below in zip(rows,rows[1:]):assert max(x[3] for x in above)<=min(x[1] for x in below),rects
 tabs=[find(x) for x in ['En Línea','Programadas','Pausa']]
 validate_responsive_controls(tabs)
 print('OK pestañas adaptables: una o dos filas sin desbordamientos',flush=True)
 # Validate actual clickable controls (not just text) and bottom safe margin.
 bottom_labels=['Aceptar','Rechazar','Disponibles']
 bottom_text=[find(n) for n in bottom_labels]
 validate_responsive_controls(bottom_text)
 tree=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 parents={child:node for node in tree.iter() for child in node}
 bottom_bounds=[]
 for label in bottom_labels:
  node=next(n for n in tree.iter('node') if n.get('text','').startswith(label))
  while node.get('class')!='android.widget.Button' and node.get('clickable')!='true' and node in parents and parents[node].tag=='node':
   node=parents[node]
  a,b,c,d=map(int,re.findall(r'\d+',node.get('bounds')))
  bottom_bounds.append((a,b,c,d))
 assert all(a>=8 and c<=w-8 and d<=h-8 for a,b,c,d in bottom_bounds),bottom_bounds
 validate_responsive_controls(bottom_bounds)
 print('OK botones inferiores completos con margen de pantalla',flush=True)
 find('Menú',True)
 find('Referidos',True,exact=True)
 find('Mis referidos')
 find('Volver a En Línea',True)
 find('Pausa',True)
 find('VUELVO')
 find('Otro tiempo')
 find('20',True)
 find('Pausar',True,exact=True)
 find('En pausa')
 assert 'TIEMPO RESTANTE' not in adb('exec-out','cat','/sdcard/ui.xml').decode(), 'Pausar no debe abrir una segunda ventana'
 assert 'Mis referidos' not in adb('exec-out','cat','/sdcard/ui.xml').decode(), 'Confirmar la pausa debe devolver a la vista principal'
 print('OK pausa desde Referidos sin mantener abierta la sección',flush=True)
 find('En pausa',True)
 find('TIEMPO RESTANTE')
 shot('pausa-con-hora')
 find('CAMBIAR DURACIÓN',True)
 find('30',True)
 find('GUARDAR NUEVA DURACIÓN',True)
 find('En pausa')
 assert 'TIEMPO RESTANTE' not in adb('exec-out','cat','/sdcard/ui.xml').decode()
 find('En pausa',True)
 find('Volver en línea ahora',True)
 find('Pausa')
 find('Pausa',True)
 find('VUELVO')
 find('Pausar',True)
 find('En pausa')
 find('En Línea',True)
 find('Pausa')
 assert 'TIEMPO RESTANTE' not in adb('exec-out','cat','/sdcard/ui.xml').decode()
 assert 'Activar ofertas' not in adb('exec-out','cat','/sdcard/ui.xml').decode()
 shot('en-linea-pausa')
 bottom=[find(x) for x in ['Aceptar','Rechazar','Disponibles']]
 validate_responsive_controls(bottom)
 find('Disponibles',True)
 find('Cerrar', True)
 find('Menú',True)
 find('Referidos', True)
 find('Mis referidos')
 find('Nuevo referido')
 adb('shell','uiautomator','dump','/sdcard/ui.xml')
 referrals_xml=adb('exec-out','cat','/sdcard/ui.xml').decode()
 assert 'Ubicación GPS' not in referrals_xml and 'Compartir GPS con Despacho' not in referrals_xml and 'Disponibles' not in referrals_xml
 shot('referidos-inline')
 find('Volver a En Línea',True)
 find('Menú',True)
 find('Mis carreras')
 find("5.0 (0)")
 shot('menu')
 passenger=find('Modo pasajero')
 social=[find(x) for x in ['Instagram','LinkedIn','YouTube','TikTok']]
 assert min(t[1] for t in social)>passenger[3] and social[0][2]<social[1][0] and social[1][2]<social[2][0],social
 assert len({t[1] for t in social})==1,social
 find('Modo pasajero')
 find('Modo pasajero',True)
 find('Solicitar a despacho')
 shot('pasajero')
 find('← Volver al modo conductor',True)
 find('En Línea',exact=True)
 find('Menú',True,exact=True)
 find('Mis carreras',exact=True)
 find('Chat',True,exact=True)
 find('Tus conversaciones por carrera')
 find('Sin conversaciones disponibles')
 shot('chat-solo-conversaciones')
 find('Volver',True)
 find('Menú',True)
 find('Cartera')
 find('Notificaciones')
 adb('shell','input','keyevent','KEYCODE_BACK')
 find('En Línea')
 find('Menú',True)
 find('Mi perfil')
 menu_xml=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 assert sum(n.get('text')=='Mi perfil' for n in menu_xml.iter('node')) == 1
 find('Mi perfil',True)
 find('Conductor de prueba')
 find('Placa: ABC-0123')
 find('Unidad 105')
 find('Datos de contacto')
 find('conductor@example.org')
 find('Cambiar correo',True)
 find('Nuevo correo',True)
 email='nuevo@example.org'
 for _ in range(3):
  adb('shell','input','keyevent','KEYCODE_MOVE_END')
  adb('shell','input','keyevent',*(['KEYCODE_DEL']*24))
  adb('shell','input','text',email)
  path='/sdcard/viper-email.xml'
  adb('shell','rm','-f',path)
  adb('shell','uiautomator','dump',path)
  if email in {n.get('text') for n in ET.fromstring(adb('exec-out','cat',path)).iter('node')}:
   break
 else:
  raise AssertionError('El emulador no escribió el correo sintético completo')
 # Submit the dialog in place; Android Back can dismiss it.
 find('Solicitar cambio',True,exact=True)
 find('Solicitud iniciada.')
 assert b'synthetic email change requested; no mail sent' in adb('logcat','-d','-s','MapProbe:I')
 find('conductor@example.org')
 find('Cambiar teléfono',True)
 find('Nuevo teléfono',True)
 adb('shell','input','keyevent','KEYCODE_MOVE_END')
 adb('shell','input','keyevent',*(['KEYCODE_DEL']*15))
 adb('shell','input','text','0987654321')
 find('Guardar teléfono',True,exact=True)
 find('+593987654321')
 find('Teléfono guardado.')
 shot('mi-perfil-contacto')
 adb('shell','input','swipe',str(w//2),str(h-180),str(h//3),'450')
 find('Mis documentos')
 find('Licencia')
 shot('mi-perfil')
 adb('shell','input','swipe',str(w//2),str(h-180),str(h//4),'450')
 find('Planilla de servicios básicos')
 find('Currículum')
 shot('documentos-conductor')
 find('Menú',True)
 find('Historial',True)
 find('$8.00')
 left=find('Mapa origen')
 right=find('Mapa destino')
 assert left[2]<right[0] and abs(left[1]-right[1])<6,(left,right)
 shot('tarjetas')
 find('Menú',True)
 find('Mis carreras',True)
 find('Mis carreras realizadas')
 find('TEST-REALIZADA')
 history_xml=adb('exec-out','cat','/sdcard/ui.xml')
 assert b'TEST-ANULADA' not in history_xml and b'TEST-PENDIENTE' not in history_xml
 shot('mis-carreras-realizadas')
 find('← Volver a Carreras en línea',True)
 find('Conductor')
 header=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 logo=next(n for n in header.iter('node') if n.get('content-desc')=='Movitour · Transporte ejecutivo y turismo')
 bounds=lambda n: tuple(map(int,re.findall(r'\d+',n.get('bounds'))))
 l,t,r,b=bounds(logo)
 menu=bounds(next(n for n in header.iter('node') if n.get('text')=='Menú'))
 title=bounds(next(n for n in header.iter('node') if n.get('text')=='Conductor'))
 assert r-l >= w*0.37, (l,r,w)
 assert abs((l+r)-w)<=4 and menu[2]<l<r<title[0],(menu,(l,t,r,b),title,w)
 print('OK logo oficial centrado en encabezado',flush=True)
 find('En Línea')
 find('Programadas',True)
 find('Ofertas libres')
 scheduled_xml=adb('exec-out','cat','/sdcard/ui.xml').decode()
 assert 'Ubicación GPS' not in scheduled_xml and 'Compartir GPS con Despacho' not in scheduled_xml
 tabs=[find(x) for x in ['En Línea','Programadas']]
 validate_responsive_controls(tabs)
 shot('programadas-inline')
 find('Menú',True)
 assert find('Inicio')[1]<find('Ciudad · Carreras en línea')[1], 'Inicio debe estar encima de Ciudad'
 find('Inicio',True)
 find('Pausa')
 assert b'Panel del conductor' not in adb('exec-out','cat','/sdcard/ui.xml')
 assert b'Ofertas libres' not in adb('exec-out','cat','/sdcard/ui.xml')
 find('En Línea',True)
 find('Solicitudes de viaje',exact=True)
 find('Programadas',True,exact=True)
 find('Mis programadas',exact=True)
 assert_no_map()
 adb('shell','input','keyevent','KEYCODE_BACK')
 find('Solicitudes de viaje',exact=True)
 assert_no_map()
 adb('shell','run-as',app,'touch','files/qa-active-map')
 find('EN CAMINO',exact=True)
 adb('logcat','-c')
 verify_point(-2.186,-79.891,'regreso')
 fixed_bounds()
 adb('shell','input','keyevent','KEYCODE_HOME')
 try:
  adb('shell','cmd','location','set-location-enabled','false')
  adb('shell','am','start','-W','-n',app+'/.MainActivity')
  fixed_bounds()
  stale_xml=adb('exec-out','cat','/sdcard/ui.xml').decode()
  assert 'Ubicación GPS' not in stale_xml and 'Ajustes GPS' in stale_xml
  shot('mapa-regreso-sin-senal')
  print('OK al volver se conserva el mapa mientras el GPS se actualiza',flush=True)
 finally:
  adb('shell','cmd','location','set-location-enabled','true')
 adb('shell','input','keyevent','KEYCODE_HOME')
 adb('shell','am','start','-W','-n',app+'/.MainActivity')
 adb('logcat','-c')
 verify_point(-2.179,-79.886,'mapa-recuperado')
 fixed_bounds()
 assert b'GPS conectado' not in adb('exec-out','cat','/sdcard/ui.xml')
 adb('shell','run-as',app,'rm','-f','files/qa-active-map')
 find('Disponibles')
 assert_no_map()
 assert_no_driver_crash()

def test_scheduled_assignment():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','scheduled','yes',app+'.test/com.movitour.driver.MapProbe')
 find('Programadas',True,exact=True)
 find('TEST-PROGRAMADA')
 find('Estado: Reservada')
 assert 'Nueva carrera de Movitour' not in adb('exec-out','cat','/sdcard/ui.xml').decode()
 find('Anular mi asignación',True,exact=True)
 find('Seleccionar motivo',True)
 find('Cruce con otra carrera',True,exact=True)
 find('Liberar asignación',True,exact=True)
 find('Mis programadas')
 assert b'synthetic scheduled assignment released; no network write' in adb('logcat','-d','-s','MapProbe:I')
 assert b'TEST-PROGRAMADA' not in adb('exec-out','cat','/sdcard/ui.xml')
 assert_no_driver_crash()


def test_active_assignment_release():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','activeRelease','yes',app+'.test/com.movitour.driver.MapProbe')
 find('EN CAMINO',exact=True)
 find('Anular mi asignación',True,exact=True)
 find('Seleccionar motivo',exact=True)
 find('Carrera equivocada',True,exact=True)
 find('Carrera equivocada',exact=True)
 for _ in range(5):
  if b'Otro motivo' not in fresh_ui(): break
  time.sleep(0.5)
 else: raise AssertionError('Elegir un motivo debe cerrar la lista')
 shot('motivo-carrera-equivocada')
 find('Liberar asignación',True,exact=True)
 find('Asignación liberada. La carrera sigue en Despacho.',exact=True)
 find('Disponibles',exact=True)
 assert_no_map()
 assert b'synthetic active assignment released; no network write' in adb('logcat','-d','-s','MapProbe:I')
 assert_no_driver_crash()

 
def test_chat_notifications():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','pm','grant',app,'android.permission.POST_NOTIFICATIONS')
 adb('shell','am','instrument','-e','chatNotices','yes',app+'.test/com.movitour.driver.MapProbe')
 def await_log(message):
  for attempt in range(35):
   log=adb('logcat','-d','-s','MapProbe:I').decode(errors='replace')
   assert 'FAIL chat notices' not in log,log
   if message in log: return
   time.sleep(1)
  raise AssertionError(('Missing chat notification checkpoint',message,log))
 try:
  find('Mensaje sintético correcto')
  await_log('PASS chat notices foreground dedup and exact target')
  shot('chat-notice-directed')
  adb('shell','input','keyevent','KEYCODE_HOME')
  await_log('PASS chat notices background')
  adb('shell','input','keyevent','KEYCODE_SLEEP')
  await_log('PASS chat notices screen locked')
  assert_no_driver_crash()
 finally:
  adb('shell','input','keyevent','KEYCODE_WAKEUP')
  adb('shell','wm','dismiss-keyguard')

 
def test_request_cards():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','requestCards','yes',app+'.test/com.movitour.driver.MapProbe')
 try:
  find('Solicitudes de viaje')
  find('QA-OLD',exact=True)
  find('$4.25',exact=True)
  assert b'Nueva carrera' not in adb('exec-out','cat','/sdcard/ui.xml'), 'Previously seen offer must not re-alert'
  assert_no_map()
  shot('solicitudes-vertical-sin-mapa')
  adb('shell','run-as',app,'touch','files/qa-request-new')
  find('Nueva carrera')
  find('QA-LATEST',exact=True)
  find('$9.75',exact=True)
  find('Forma de pago · Efectivo',exact=True)
  find('Aceptar por $9.75',exact=True)
  assert_no_map()
  shot('solicitud-precio-sin-mapa')
  find('Rechazar',True,exact=True)
  find('Nueva carrera')
  find('QA-NEW-FREE',exact=True)
  find('$6.10',exact=True)
  find('Forma de pago por confirmar',exact=True)
  assert_no_map()
  find('Omitir',True,exact=True)
  find('Solicitudes de viaje')
  time.sleep(5)
  assert b'Nueva carrera' not in fresh_ui(), 'Duplicate alert without relaunch'
  find('Programadas',True)
  adb('shell','run-as',app,'touch','files/qa-request-relaunch')
  time.sleep(7)
  find('Mis programadas')
  assert b'Nueva carrera' not in fresh_ui(), 'Must not interrupt Programadas'
  find('En Línea',True,exact=True)
  find('Nueva carrera')
  find('QA-OLD',exact=True)
  find('Rechazar',True,exact=True)
  time.sleep(6)
  find('Solicitudes de viaje')
  assert b'Nueva carrera' not in fresh_ui()
  logs=adb('logcat','-d','-s','MapProbe:I')
  assert logs.count(b'synthetic offer relaunch consumed once')==1
  assert logs.count(b'synthetic assignment rejected QA-LATEST')==1
  assert logs.count(b'synthetic assignment rejected QA-OLD')==1
  assert b'synthetic assignment rejected QA-NEW-FREE' not in logs and b'mock accepted' not in logs
  assert_no_driver_crash()
 finally:
  adb('shell','run-as',app,'rm','-f','files/qa-request-new','files/qa-request-relaunch')


errors=[]
for name,test in [("Liberación activa antes de abordar",test_active_assignment_release),("Programadas: regla de 50 y liberación sin cancelar",test_scheduled_assignment),("Seguridad: 911 y chat interno",test_driver_safety),("Aviso, aceptación y cierre",test_offer_and_checkout),("Controles visibles con GPS en pantalla compacta",test_compact_controls),("Mapa, GPS y navegación",test_map_and_navigation),("Notificaciones de chat: destino, duplicados y segundo plano",test_chat_notifications),("Solicitudes nuevas: lista sin mapa, privacidad y relanzamiento",test_request_cards)]:
 try:
  scenario=re.sub(r"[^a-z0-9]+","-",name.lower()).strip("-")
  test()
  print("PASS",name,flush=True)
 except Exception as exc:
  import traceback
  traceback.print_exc()
  print(adb('logcat','-b','crash','-d').decode(errors='replace'),flush=True)
  try:
   anr=adb('logcat','-b','events','-d').decode(errors='replace')
   print('ANR events:',[line for line in anr.splitlines() if 'am_anr' in line],flush=True)
   print('ANR detail:',adb('shell','dumpsys','activity','lastanr').decode(errors='replace'),flush=True)
  except Exception as diag:
   print('Could not collect ANR diagnosis:',str(diag),flush=True)
  errors.append(name)
  print("FAIL",name,str(exc),flush=True)
 finally:
  adb('shell','am','force-stop',app)
if errors:
 raise SystemExit("Pruebas pendientes: "+", ".join(errors))
# Separate synthetic conversation to verify header and composer while the IME is open.
adb('shell','settings','put','secure','show_ime_with_hard_keyboard','1')
try:
 sp.check_call(['python3','android-driver/tests/probe-chat-ime.py'])
finally:
 adb('shell','settings','delete','secure','show_ime_with_hard_keyboard')
 adb('shell','am','force-stop',app)
