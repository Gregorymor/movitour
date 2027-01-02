import subprocess as sp,time,xml.etree.ElementTree as ET,re,os,struct,sys
FOCUS='--focus' in sys.argv
def adb(*args):
 return sp.check_output(['adb',*args],timeout=25)
def shot(name):
 open(name+'.png','wb').write(adb('exec-out','screencap','-p'))
def find(label,tap=False,exact=False):
 for i in range(6):
  time.sleep(1)
  try:
   adb('shell','rm','-f','/sdcard/ui.xml')
   adb('shell','uiautomator','dump','/sdcard/ui.xml')
   tree=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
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
  for n in tree.iter('node'):
   if (n.get('text','')==label if exact else n.get('text','').startswith(label)) or n.get('content-desc','')==label:
    if tap:
     a,b,c,d=map(int,re.findall(r'\d+',n.get('bounds')))
     adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
    print('OK',label,flush=True)
    return tuple(map(int,re.findall(r'\d+',n.get('bounds'))))

 shot('error')
 raise Exception((label,[n.get('text') for n in tree.iter('node') if n.get('text')]))
def tap_transition(source, target, source_exact=True, target_exact=True, max_attempts=4):
 # Re-read active UI before each click, never toggle again after the expected transition.
 def matches(node,label,exact):
  text=node.get('text','')
  return (text==label if exact else text.startswith(label)) or node.get('content-desc','')==label
 for attempt in range(max_attempts):
  try:
   adb('shell','rm','-f','/sdcard/ui.xml')
   adb('shell','uiautomator','dump','/sdcard/ui.xml')
   tree=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
   if any(matches(n,target,target_exact) for n in tree.iter('node')):
    print('OK transition',source,'->',target,flush=True)
    return
   candidates=[n for n in tree.iter('node') if matches(n,source,source_exact) and n.get('enabled')!='false']
   if candidates:
    node=candidates[0]
    a,b,c,d=map(int,re.findall(r'\d+',node.get('bounds')))
    if c>a and d>b: adb('shell','input','touchscreen','tap',str((a+c)//2),str((b+d)//2))
   time.sleep(.7)
  except (sp.CalledProcessError,sp.TimeoutExpired,ET.ParseError) as exc:
   print('retry fresh transition inspection',str(exc),flush=True)
 find(target,exact=target_exact)

app='com.movitour.driver'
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
for boot_attempt in range(3):
 try:
  adb('shell','input','keyevent','KEYCODE_WAKEUP')
  adb('shell','wm','dismiss-keyguard')
  adb('shell','am','start','-W','-n',app+'/.MainActivity')
  find('Bienvenido a Movitour')
  assert_no_driver_crash()
  break
 except Exception:
  assert_no_driver_crash()
  if boot_attempt==2:
   print(adb('logcat','-b','crash','-d').decode(errors='replace')[-12000:],flush=True)
   raise
  time.sleep(2)
shot('inicio')
def open_panel(control, expected):
 # On the first launch, Android may discard a tap during window focus transition.
 # Retry ONLY if fresh screen inspection confirms the initial login still visible.
 find(control,exact=True)
 time.sleep(2)
 find(control,True,exact=True)
 try:
  find(expected,exact=True)
 except Exception:
  adb('shell','rm','-f','/sdcard/ui.xml')
  adb('shell','uiautomator','dump','/sdcard/ui.xml')
  labels={n.get('text') for n in ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml')).iter('node')}
  if expected in labels: return
  if not {'Bienvenido a Movitour',control} <= labels: raise
  find(control,True,exact=True)
  find(expected,exact=True)
if not FOCUS:
 open_panel('Huella','Ingreso rápido y seguro')
 shot('acceso-rapido')
 find('Activar al ingresar',True)
 find('Huella no disponible')
 shot('huella-sin-configurar')
 find('Omitir',True)
 find('WhatsApp',True)
 find('Acceso por WhatsApp')
 shot('acceso-whatsapp')
 find('Volver',True)
 find('Bienvenido a Movitour')
def test_driver_safety():
 # Use the actual driver drawer with a synthetic dialer; never launch/call 911.
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument',app+'.test/com.movitour.driver.MapProbe')
 find('Menú',True)
 size=adb('shell','wm','size').decode()
 width,height=map(int,re.findall(r'(\d+)x(\d+)',size)[-1])
 adb('shell','input','swipe',str(width//4),str(height*65//100),str(width//4),str(height*35//100),'350')
 find('Seguridad',True)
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
 adb('emu','geo','fix','-79.889','-2.181')
 # Test the real offer UI against fictional assignments without making any API calls.
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','offers','yes',app+'.test/com.movitour.driver.MapProbe')
 find('Nueva carrera')
 assert b'TEST-001' in adb('exec-out','cat','/sdcard/ui.xml')
 first_offer=adb('exec-out','cat','/sdcard/ui.xml').decode()
 assert '0900000000' not in first_offer and 'Pasajero Ejemplo' not in first_offer
 for expected in ['Origen','Destino','Parque Centenario','Malecón 2000','Tu tarifa: $8.00']:
  assert expected in first_offer,expected
 def top(text):
  labels=[(n.get('text',''),n.get('bounds','')) for n in ET.fromstring(first_offer).iter('node') if n.get('text')]
  matches=[bounds for label,bounds in labels if label==text or label.startswith(text+' · ')]
  assert len(matches)==1,(text,labels)
  return int(re.findall(r'\d+',matches[0])[1])
 assert top('Origen') < top('Destino') < top('Tu tarifa: $8.00')
 print('OK primer aviso muestra en orden origen, destino y tarifa sin datos de contacto',flush=True)
 assert b'pickup distance checks passed' in adb('logcat','-d','-s','MapProbe:I')
 assert b'official tone eight repeats packaged' in adb('logcat','-d','-s','MapProbe:I')
 find('Responde en')
 adb('shell','input','tap','2','2')
 adb('shell','input','keyevent','KEYCODE_BACK')
 find('Responde en')
 assert b'mock accepted' not in adb('logcat','-d','-s','MapProbe:I')
 print('OK tocar fuera o usar Atrás no cierra ni acepta la oferta',flush=True)
 shot('aviso-carrera')
 tap_transition('Rechazar','TEST-002',target_exact=False)
 find('Nueva carrera')
 assert b'Carreras para aceptar' not in adb('exec-out','cat','/sdcard/ui.xml'), 'Rechazar no abre otra pantalla'
 assert b'TEST-002' in adb('exec-out','cat','/sdcard/ui.xml')
 find('Responde en')
 offer_screen=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 minutes={n.get('text'):tuple(map(int,re.findall(r'\d+',n.get('bounds'))))
          for n in offer_screen.iter('node') if re.fullmatch(r'\d+',n.get('text',''))}
 assert set(minutes)=={'15','20'},minutes
 assert len({(b[1],b[3]) for b in minutes.values()})==1,minutes
 first_countdown=next(int(re.search(r'\d+',n.get('text')).group()) for n in offer_screen.iter('node') if n.get('text','').startswith('Responde en'))
 assert 41 <= first_countdown <= 60,first_countdown
 time.sleep(32)
 find('Nueva carrera')
 assert b'TEST-002' in adb('exec-out','cat','/sdcard/ui.xml')
 find('Responde en')
 offer_screen=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 remaining=next(int(re.search(r'\d+',n.get('text')).group()) for n in offer_screen.iter('node') if n.get('text','').startswith('Responde en'))
 assert 1 <= remaining < first_countdown,remaining
 shot('aviso-una-fila')
 time.sleep(remaining + 2)
 find('Disponibles',True)
 find('TEST-002')
 find('En espera',True)
 find('TEST-001')
 find('Ubicación GPS',exact=True)
 find('Referencia: Puerta azul',exact=True)
 find('Avenida de prueba',exact=True)
 find('Referencia: Entrada lateral',exact=True)
 assert b'maps.example/pickup' not in adb('exec-out','cat','/sdcard/ui.xml')
 assert b'mock accepted' not in adb('logcat','-d','-s','MapProbe:I'), 'Dismissed offers must not write'
 find('Cerrar',True)
 adb('shell','input','keyevent','KEYCODE_HOME')
 adb('shell','am','start','-W','-n',app+'/.MainActivity')
 find('Disponibles')
 assert b'Nueva carrera' not in adb('exec-out','cat','/sdcard/ui.xml'), 'El aviso no debe reaparecer'
 print('OK el rechazo y el vencimiento conservan ambas carreras disponibles',flush=True)
 
 # Take the previously released offer from En espera, not an assigned ride.
 find('Disponibles',True)
 find('En espera',True)
 find('Llegada: 10 min · por defecto',exact=True)
 find('Aceptar carrera',True)
 find('Carrera confirmada')
 find('Tu tarifa: $8.00',exact=True)
 find('Pasajero Ejemplo')
 assert '0900000000' not in adb('exec-out','cat','/sdcard/ui.xml').decode()
 find('Parque Centenario')
 find('Referencia: Puerta de prueba')
 find('GPS Origen',True)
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
 find('GPS Destino',True)
 find('Ruta en Viper · Destino')
 find('Volver a detalles',True)
 shot('ruta-carrera-confirmada')
 find('Continuar carrera',True)
 heading=find('En camino',exact=True)
 verify_top_pixels('Ocupado')
 # Active work cannot be paused even if the user drags or taps the availability status.
 a,b,c,d=find('Ocupado',True,exact=True)
 size=adb('shell','wm','size').decode()
 width,height=map(int,re.findall(r'(\d+)x(\d+)',size)[-1])
 adb('shell','input','swipe',str(min(c-10,width-int(width*.085))),str((b+d)//2),str(a+12),str((b+d)//2),'360')
 find('Ocupado',exact=True)
 assert b'Vuelvo' not in adb('exec-out','cat','/sdcard/ui.xml') and b'En pausa' not in adb('exec-out','cat','/sdcard/ui.xml')
 shot('ocupado-protegido')
 # Temporarily shorten the idle timeout on the emulator, never on user devices.
 old_timeout=adb('shell','settings','get','system','screen_off_timeout').decode().strip()
 old_stay=adb('shell','settings','get','global','stay_on_while_plugged_in').decode().strip()
 try:
  adb('shell','settings','put','global','stay_on_while_plugged_in','0')
  adb('shell','settings','put','system','screen_off_timeout','5000')
  time.sleep(8)
  power=adb('shell','dumpsys','power').decode()
  assert 'mWakefulness=Awake' in power, 'An accepted trip must prevent automatic screen sleep'
  find('En camino',exact=True)
 finally:
  if old_timeout.isdigit(): adb('shell','settings','put','system','screen_off_timeout',old_timeout)
  else: adb('shell','settings','delete','system','screen_off_timeout')
  if old_stay.isdigit(): adb('shell','settings','put','global','stay_on_while_plugged_in',old_stay)
  else: adb('shell','settings','delete','global','stay_on_while_plugged_in')
 print('OK pantalla despierta durante carrera aceptada',flush=True)
 boarding_button=find('Iniciar viaje')
 map_lines=[line for line in adb('logcat','-d','-s','MapProbe:I').decode().splitlines() if 'mapBounds ' in line]
 if map_lines:
  map_top,map_bottom=map(int,map_lines[-1].split('mapBounds ')[1].split())
  assert heading[1] < map_top < map_bottom <= boarding_button[1], (heading,map_top,map_bottom,boarding_button)
 assert find('Programadas')[3] <= heading[1] < boarding_button[1]
 assert abs(find('Notificar llegada')[1]-boarding_button[1]) < 10
 details=find('Detalles de la carrera',exact=True)
 assert details[0]>boarding_button[0] and abs((details[1]+details[3])-(boarding_button[1]+boarding_button[3]))<35, (details,boarding_button)
 find('Detalles de la carrera',True,exact=True)
 find('Carrera confirmada')
 find('TEST-001',exact=True)
 find('Tu tarifa: $8.00',exact=True)
 call=find('Llamar al pasajero',exact=True)
 write=find('Escribir al pasajero',exact=True)
 assert call[2] <= write[0] and call[1] < write[3] and write[1] < call[3], (call,write)
 shot('contacto-cliente-whatsapp')
 find('Escribir al pasajero',True,exact=True)
 find('No se pudo abrir WhatsApp. Puedes llamar al pasajero.',exact=True)
 print('OK acciones de llamada y WhatsApp en Carrera confirmada sin enviar mensajes',flush=True)
 find('Continuar carrera',True,exact=True)
 adb('shell','uiautomator','dump','/sdcard/ui.xml')
 active_xml=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 active_labels={n.get('text') for n in active_xml.iter('node')}
 assert not {'Aceptar','Rechazar','Disponibles'} & active_labels, active_labels
 assert not any((label or '').startswith('TEST-001') for label in active_labels)
 shot('carrera-activa-controles-abajo')
 # The mock confirms ETA is exactly 10; the transient success caption can be missed.
 assert adb('logcat','-d','-s','MapProbe:I').count(b'mock accepted TEST-001')==1
 assert_no_driver_crash()
 assert b'TEST-ANTERIOR' not in adb('exec-out','cat','/sdcard/ui.xml')
 find('Notificar llegada',True,exact=True)
 find('En espera · 00:')
 adb('shell','uiautomator','dump','/sdcard/ui.xml')
 tree=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 before=next(n.get('text') for n in tree.iter('node') if 'En espera ·' in n.get('text',''))
 time.sleep(2)
 adb('shell','uiautomator','dump','/sdcard/ui.xml')
 assert before.encode() not in adb('exec-out','cat','/sdcard/ui.xml'), 'El contador de espera debe avanzar'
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
 check_active_button('✓ Notificar llegada')
 find('✓ Notificar llegada',True,exact=True)
 find('✓ Notificar llegada',exact=True)
 assert adb('logcat','-d','-s','MapProbe:I').count(b'synthetic arrival confirmed once')==1
 assert adb('logcat','-d','-s','MapProbe:I').count(b'synthetic arrival WhatsApp prepared, not sent')==2
 shot('carrera-en-espera')
 find('Iniciar viaje',True)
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
 tap_transition('Volver a detalles','Continuar carrera')
 tap_transition('Continuar carrera','Navegar')
 find('A bordo',exact=True)
 check_active_button('✓ A bordo')
 shot('carrera-abordado')
 find('Anular mi asignación',True,exact=True)
 find('Seleccionar motivo',exact=True)
 find('Problema con el vehículo',True,exact=True)
 find('Envía el motivo a Despacho.')
 shot('anular-asignacion-activa')
 find('Abrir chat de Despacho',True,exact=True)
 find('✓ A bordo',exact=True)
 assert b'synthetic cancellation draft; no status change and no message sent' in adb('logcat','-d','-s','MapProbe:I')
 print('OK anulación activa prepara el motivo sin anular ni enviar automáticamente',flush=True)
 find('+ Direcciones',True,exact=True)
 find('Nueva dirección o parada',True)
 adb('shell','input','text','Parada%sde%sprueba')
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
 assert find('Pasajero ·')[1] < find('Tu tarifa asignada')[1]
 centers=[(b[0]+b[2])/2 for b in (find('TEST-001',exact=True),find('Tu tarifa asignada',exact=True),find('$8.00',exact=True))]
 assert max(centers)-min(centers)<8,centers
 shot('fin-viaje-tarifa-centrada')
 tap_exact('Confirmar')
 find('TARIFA A COBRAR')
 find('TU TARIFA')
 find('$8.00',exact=True)
 find('$5.50')
 find('Confirma que recibiste el pago')
 find('Dictar comentario')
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
  a,b,c,d=find('TARIFA A COBRAR')
  adb('shell','input','swipe',str((a+c)//2),str(d+250),str((a+c)//2),str(b+20),'400')
  find('Tiempo de espera (minutos)',True,exact=True)
  adb('shell','input','text','7')
  adb('shell','input','keyevent','KEYCODE_BACK')
  find('Comentario o novedades',True,exact=True)
  adb('shell','input','text','Prueba%sde%scierre')
  adb('shell','input','keyevent','KEYCODE_BACK')
  shot('cobro-espera-novedad')
 finally:
  adb('shell','settings','delete','secure','show_ime_with_hard_keyboard')
 tap_exact('Cobrar y cerrar', choose_last=True)
 for _ in range(20):
  if b'mock closed TEST-001' in adb('logcat','-d','-s','MapProbe:I'):break
  time.sleep(.3)
 assert adb('logcat','-d','-s','MapProbe:I').count(b'mock closed TEST-001 with wait and comment')==1
 adb('shell','run-as',app,'rm','-f','files/test-poll-unavailable')
 print('OK cierre confirmado por servidor pese al fallo de la lista',flush=True)
 find('Disponibles')
 assert not any('En destino' == (n.get('text') or '') for n in ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml')).iter('node'))
 assert b'TEST-ANTERIOR' not in adb('exec-out','cat','/sdcard/ui.xml')
 print('OK progreso del conductor y pantalla En Línea sin registros anteriores',flush=True)
 find('Disponibles',True)
 find('En espera',True)
 find('Tus carreras por cerrar (2)')
 find('Retomar TEST-CIERRE-1',True)
 find('En camino',exact=True)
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
  find('Programadas')
  for label in ['Calle','Disponibles']:
   bounds=find(label)
   assert bounds[1]<bounds[3] and bounds[3]<=1244 and 0 < bounds[0] < bounds[2] < 720,(label,bounds)
  shot('controles-compactos')
  adb('shell','am','force-stop',app)
  adb('shell','wm','size','640x1280')
  adb('shell','settings','put','system','font_scale','1.30')
  adb('shell','am','instrument','-e','compactActive','yes',app+'.test/com.movitour.driver.MapProbe')
  positions={label:find(label,exact=True) for label in
      ['✓ A bordo','Terminar carrera','Detalles de la carrera','+ Direcciones','Espera','Anular mi asignación']}
  for label,(l,t,r,b) in positions.items():
   assert 0<l<r<640 and 0<t<b<1280,(label,l,t,r,b)
  assert positions['Detalles de la carrera'][1]>positions['✓ A bordo'][1],positions
  nav=find('Navegar',exact=True)
  raw=adb('logcat','-d','-s','MapProbe:I').decode()
  matches=re.findall(r'mapBounds (\d+) (\d+)',raw)
  assert matches,raw
  end=int(matches[-1][1])
  # Locate the actual light card surface, not the text label's vertical padding.
  raw_pixels=adb('exec-out','screencap')
  width,height,pf=struct.unpack_from('<III',raw_pixels)
  offset=len(raw_pixels)-width*height*4
  assert pf in (1,2) and offset in (12,16)
  x=width//2
  cards=[]
  for y in range(end,min(nav[1]+1,height)):
   pos=offset+(y*width+x)*4
   if raw_pixels[pos:pos+3]==bytes((241,245,250)): cards.append(y)
  assert cards,(end,nav)
  gap=min(cards)-end
  assert 0<=gap<=28,(end,nav,gap)
  print('OK mapa activo termina junto a tarjeta Navegar, gap '+str(gap)+'px a 320dp',flush=True)
  shot('botonera-activa-adaptable')
  print('OK botonera activa completa a 320 dp y fuente ampliada',flush=True)
 finally:
  adb('shell','am','force-stop',app)
  adb('shell','wm','size','reset')
  adb('shell','wm','density','reset')
  adb('shell','settings','put','system','font_scale','1.0')

def verify_top_pixels(status):
 labels=[find(x,exact=True) for x in ['Chat','Programadas',status]]
 raw=adb('exec-out','screencap')
 width,height,pf=struct.unpack_from('<III',raw)
 offset=len(raw)-width*height*4
 assert pf in (1,2) and offset in (12,16)
 centers=[(a+c)//2 for a,b,c,d in labels]
 cy=sum((b+d)//2 for a,b,c,d in labels)//3
 navy=bytes((17,42,73))
 rows=[]
 for y in range(max(0,cy-int(height*.045)),min(height,cy+int(height*.045))):
  base=offset+y*width*4
  segs=[]; start=None
  for x in range(width):
   valid=raw[base+4*x:base+4*x+3]==navy
   if valid and start is None:start=x
   if not valid and start is not None:
    if x-start>width*.16:segs.append((start,x))
    start=None
  hits=[next((b-a for a,b in segs if a<=cx<b),None) for cx in centers]
  if all(n is not None for n in hits) and max(hits)-min(hits)<=3:rows.append((y,hits))
 above=[v for v in rows if v[0]<cy];below=[v for v in rows if v[0]>cy]
 assert above and below,(status,labels,rows)
 top=above[0];bottom=below[-1]
 assert bottom[0]-top[0]>=int(height*.028),(status,top,bottom)
 print('PIXEL TOP CHROME',status,'top',top,'bottom',bottom,'height',bottom[0]-top[0],flush=True)
 shot('tres-pestanas-'+status.lower().replace(' ','-'))

def test_map_and_navigation():
 adb('shell','cmd','statusbar','collapse')
 adb('shell','am','force-stop',app)
 adb('shell','am','instrument',app+'.test/com.movitour.driver.MapProbe')
 time.sleep(6)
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
  tab=find('Programadas')
  footer=find('Disponibles')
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
 assert map_bounds[1]-map_bounds[0]>=h*0.51,(map_bounds,h)
 print('OK mapa ampliado conserva su marco',flush=True)
 verify_top_pixels('En línea')
 tabs=[find(x) for x in ['Chat','Programadas','En línea']]
 assert not {'En Línea','Libre','Referidos'} & labels
 assert max(t[1] for t in tabs)-min(t[1] for t in tabs)<12, tabs
 a,b,c,d=find('En línea')
 adb('shell','input','swipe',str(min(c-10,w-int(w*.085))),str((b+d)//2),str(a+12),str((b+d)//2),'360')
 find('Vuelvo')
 find('Otro tiempo')
 find('20',True)
 # Match the action button exactly, not the title.
 ui=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 b=next(n for n in ui.iter('node') if n.get('text')=='Pausar')
 a,t,c,d=map(int,re.findall(r'\d+',b.get('bounds')))
 adb('shell','input','tap',str((a+c)//2),str((t+d)//2))
 find('En pausa')
 verify_top_pixels('En pausa')
 assert 'Hora de regreso:' not in adb('exec-out','cat','/sdcard/ui.xml').decode(), 'Pausar no debe abrir una segunda ventana'
 find('En pausa',True)
 find('Hora de regreso:')
 shot('pausa-con-hora')
 find('Cambiar duración',True)
 find('30',True)
 find('Guardar duración',True)
 find('En pausa')
 assert 'Hora de regreso:' not in adb('exec-out','cat','/sdcard/ui.xml').decode()
 find('En pausa',True)
 find('Volver en línea ahora',True)
 find('En línea')
 find('En línea',True)
 find('Vuelvo')
 find('Pausar',True)
 find('En pausa')
 a,b,c,d=find('En pausa')
 adb('shell','input','swipe',str(a+12),str((b+d)//2),str(min(c-10,w-int(w*.085))),str((b+d)//2),'360')
 find('En línea')
 assert 'Hora de regreso:' not in adb('exec-out','cat','/sdcard/ui.xml').decode()
 assert 'Activar ofertas' not in adb('exec-out','cat','/sdcard/ui.xml').decode()
 shot('en-linea-pausa')
 bottom=[find(x) for x in ['Aceptar','Rechazar','Disponibles']]
 assert max(t[1] for t in bottom)-min(t[1] for t in bottom)<10
 find('Disponibles',True)
 find('Cerrar', True)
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
 find('Menú',True)
 find('Chat',True)
 find('Tus conversaciones por carrera')
 find('Sin conversaciones disponibles')
 shot('chat-solo-conversaciones')
 find('Inicio',True)
 find('Menú',True)
 find('Cartera')
 find('Notificaciones')
 adb('shell','input','keyevent','KEYCODE_BACK')
 find('Programadas')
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
 find('Solicitar cambio de teléfono',True)
 find('Nuevo teléfono',True)
 adb('shell','input','keyevent','KEYCODE_MOVE_END')
 adb('shell','input','keyevent',*(['KEYCODE_DEL']*15))
 adb('shell','input','text','0987654321')
 find('Solicitar cambio',True,exact=True)
 find('+593900000000',exact=True)
 find('Nuevo número pendiente de aprobación: +593987654321',exact=True)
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
 find('Programadas')
 find('Programadas',True)
 find('Ofertas libres')
 scheduled_xml=adb('exec-out','cat','/sdcard/ui.xml').decode()
 assert 'Ubicación GPS' not in scheduled_xml and 'Compartir GPS con Despacho' not in scheduled_xml
 tabs=[find(x) for x in ['Programadas','En línea']]
 assert max(t[1] for t in tabs)-min(t[1] for t in tabs)<12
 shot('programadas-inline')
 find('Menú',True)
 assert find('Inicio')[1]<find('Ciudad · Carreras en línea')[1], 'Inicio debe estar encima de Ciudad'
 find('Inicio',True)
 find('En línea')
 assert b'Panel del conductor' not in adb('exec-out','cat','/sdcard/ui.xml')
 assert b'Ofertas libres' not in adb('exec-out','cat','/sdcard/ui.xml')
 find('Programadas',True)
 adb('shell','input','keyevent','KEYCODE_BACK')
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
 assert_no_driver_crash()

def test_scheduled_assignment():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','scheduled','yes',app+'.test/com.movitour.driver.MapProbe')
 open_panel('Programadas','TEST-PROGRAMADA')
 find('Estado: Reservada')
 assert 'Nueva carrera de Movitour' not in adb('exec-out','cat','/sdcard/ui.xml').decode()
 if 'Anular mi asignación' not in adb('exec-out','cat','/sdcard/ui.xml').decode():
  adb('shell','input','swipe','500','1550','500','770','350')
 find('Anular mi asignación',True,exact=True)
 find('Seleccionar motivo',True)
 find('Cruce con otra carrera',True,exact=True)
 find('Liberar asignación',True,exact=True)
 find('Mis programadas')
 assert b'TEST-PROGRAMADA' not in adb('exec-out','cat','/sdcard/ui.xml')
 assert b'synthetic scheduled assignment released; no network write' in adb('logcat','-d','-s','MapProbe:I')
 adb('shell','am','force-stop',app)
 adb('shell','am','instrument','-e','scheduled','early',app+'.test/com.movitour.driver.MapProbe')
 open_panel('Programadas','TEST-PROGRAMADA')
 find('Estado: Programada')
 shot('aceptar-programada')
 find('Aceptar',True,exact=True)
 find('10',True,exact=True)
 find('Confirmar aceptación',True)
 find('Carrera confirmada')
 adb('shell','input','keyevent','KEYCODE_BACK')
 find('Iniciar viaje')
 assert b'early accepted' in adb('logcat','-d','-s','MapProbe:I')
 assert_no_driver_crash()


def test_active_assignment_release():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','activeRelease','yes',app+'.test/com.movitour.driver.MapProbe')
 find('En camino',exact=True)
 find('Anular mi asignación',True,exact=True)
 find('Seleccionar motivo',exact=True)
 find('Carrera equivocada',True,exact=True)
 shot('motivo-carrera-equivocada')
 find('Confirmar liberación',True,exact=True)
 find('Asignación liberada. La carrera sigue en Despacho.',exact=True)
 find('Disponibles',exact=True)
 assert b'synthetic active assignment released; no network write' in adb('logcat','-d','-s','MapProbe:I')
 assert_no_driver_crash()


def test_alert_handoff():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','pm','grant',app,'android.permission.POST_NOTIFICATIONS')
 adb('shell','cmd','appops','set',app,'USE_FULL_SCREEN_INTENT','allow')
 adb('shell','run-as',app,'rm','-f','files/qa-lock-TEST-001','files/qa-lock-TEST-002')
 adb('shell','am','instrument','-e','alertHandoff','yes',app+'.test/com.movitour.driver.MapProbe')
 find('Conductor')
 for index,ride in enumerate(['TEST-002','TEST-001']):
  if index: adb('shell','input','keyevent','KEYCODE_HOME')
  adb('shell','run-as',app,'touch','files/qa-lock-'+ride)
  find('Nueva carrera de Movitour',exact=True)
  tap_transition('Ver oferta',ride,target_exact=False)
  find('Responde en')
  assert b'mock accepted' not in adb('logcat','-d','-s','MapProbe:I')
  shot('aviso-abierto-'+ride)
 print('OK Ver oferta abre identificador exacto desde primer y segundo plano, no acepta',flush=True)

def test_route_recalculate():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','routeFlow','yes',app+'.test/com.movitour.driver.MapProbe')
 find('Ruta en Viper · Recogida')
 for _ in range(3):
  adb('emu','geo','fix','-79.9','-2.1')
  time.sleep(2)
 find('Iniciar ruta',True,exact=True)
 find('NAVEGACIÓN ACTIVA',exact=True)
 find('Gira a la derecha')
 find('Recalcular',True,exact=True)
 find('NAVEGACIÓN ACTIVA',exact=True)
 find('Gira a la derecha')
 find('Recalcular',exact=True)
 assert adb('logcat','-d','-s','MapProbe:I').count(b'synthetic route loaded')>=2
 shot('ruta-recalculada-activa')
 print('OK Iniciar ruta y Recalcular mantienen seguimiento activo, no cambian etapa',flush=True)

def test_relaunch():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','pm','grant',app,'android.permission.POST_NOTIFICATIONS')
 adb('shell','cmd','appops','set',app,'USE_FULL_SCREEN_INTENT','allow')
 adb('shell','run-as',app,'rm','-f','files/qa-relaunch-mode')
 adb('shell','am','instrument','-e','relaunchFlow','yes',app+'.test/com.movitour.driver.MapProbe')
 find('Disponibles')
 def mode(value):
  adb('shell','run-as',app,'sh','-c',"'echo "+value+" > files/qa-relaunch-mode'")
 mode('released')
 time.sleep(5)
 mode('first')
 find('RELAUNCH-001')
 find('Responde en')
 shot('relanzamiento-frente')
 tap_transition('Rechazar','Disponibles')
 time.sleep(6)
 adb('shell','uiautomator','dump','/sdcard/ui.xml')
 assert b'Responde en' not in adb('exec-out','cat','/sdcard/ui.xml')
 mode('released')
 time.sleep(5)
 adb('shell','input','keyevent','KEYCODE_HOME')
 mode('second')
 time.sleep(5)
 active=adb('shell','dumpsys','notification','--noredact')
 assert b'Nueva carrera de Movitour' in active and b'dispatch_ride_alert_v5' in active, 'missing relaunch native alert'
 # Use fully expanded Android tray rather than the moving heads-up overlay.
 adb('shell','cmd','statusbar','expand-notifications')
 find('Ver oferta',True,exact=True)
 for _ in range(6):
  time.sleep(1)
  if b'relaunch intent exact=True'.lower() in adb('logcat','-d','-s','MapProbe:I').lower():break
 else:
  # Retry only while no Intent was delivered and the same real action is visible.
  adb('shell','cmd','statusbar','expand-notifications')
  find('Ver oferta',True,exact=True)
 assert b'relaunch intent exact=true' in adb('logcat','-d','-s','MapProbe:I'),adb('logcat','-d','-s','MapProbe:I')
 adb('shell','cmd','statusbar','collapse')
 find('RELAUNCH-001')
 find('Responde en')
 shot('relanzamiento-segundo-plano')
 assert b'relaunch decision open_exact' in adb('logcat','-d','-s','MapProbe:I')
 # Simulate the notification shade/activity briefly leaving RESUMED after verified handoff.
 adb('shell','input','keyevent','KEYCODE_HOME')
 time.sleep(1)
 adb('shell','am','start','-n',app+'/.MainActivity')
 find('RELAUNCH-001')
 find('Responde en')
 shot('relanzamiento-retorno-lifecycle')
 assert adb('logcat','-d','-s','MapProbe:I').count(b'relaunch decision open_exact')==1
 assert b'synthetic relaunch ledger dedupe and persistent restart pass' in adb('logcat','-d','-s','MapProbe:I')
 assert b'Must never autoaccept' not in adb('logcat','-d','-s','MapProbe:I')
 print('OK mismo voucher relanzado, nuevo evento alerta en primer y segundo plano sin duplicado',flush=True)

def test_navigation_choice():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','navigationChoice','yes',app+'.test/com.movitour.driver.MapProbe')
 # The fixture can take >4 XML inspections before its first frame. Wait for
 # the actual content/permission layout, seed GPS, then tap the exact button.
 find('Navegar',exact=True)
 for _ in range(3):
  adb('emu','geo','fix','-79.9','-2.1');time.sleep(1)
 find('GPS ±')
 find('En camino',exact=True)
 find('Navegar',exact=True)
 tap_transition('Navegar','Ruta en Viper · Recogida',max_attempts=8)
 for _ in range(3):
  adb('emu','geo','fix','-79.9','-2.1')
  time.sleep(1)
 find('NAVEGACIÓN ACTIVA')
 find('Gira a la derecha')
 shot('navegar-interno-recogida')
 def share(url):
  adb('shell','am','start','-a','android.intent.action.SEND','-t','text/plain','--es','android.intent.extra.TEXT',"'"+url+"'",'-n',app+'/.NavigationShareActivity')
 # A shared alternate must NOT override an existing official point.
 share('https://maps.google.com/?q=-2.2%2C-79.8')
 find('Ruta en Viper · Recogida')
 find('NAVEGACIÓN ACTIVA')
 assert b'shared destination internal no write' not in adb('logcat','-d','-s','MapProbe:I')
 tap_transition('Volver a detalles','Continuar carrera')
 tap_transition('Continuar carrera','Navegar')
 tap_transition('Iniciar viaje','Confirmar abordaje')
 tap_transition('Confirmar','Buscar destino')
 find('Destino ficticio')
 # Explicit capture of the location where the driver already is, no Google route.
 for _ in range(3):
  adb('emu','geo','fix','-79.9','-2.1');time.sleep(1)
 before=adb('logcat','-d','-s','MapProbe:I').count(b'destination internal no write')
 tap_transition('Usar mi ubicación actual','Mi ubicación actual',target_exact=False)
 tap_transition('Confirmar punto','Punto confirmado con tu ubicación actual.',target_exact=False)
 assert adb('logcat','-d','-s','MapProbe:I').count(b'destination internal no write')==before
 shot('ubicacion-actual-confirmada-sin-ruta')
 tap_transition('Buscar dirección','Buscar destino')
 tap_transition('Seleccionar punto en el mapa','Toca el mapa',target_exact=False)
 find('Nombre del lugar')
 find('Referencia (opcional)')
 shot('ajustar-pin-en-mapa')
 tap_transition('Confirmar punto','Punto confirmado con tu ubicación actual.',target_exact=False)
 assert adb('logcat','-d','-s','MapProbe:I').count(b'destination internal no write')==before
 shot('pin-confirmado')
 tap_transition('Buscar dirección','Buscar destino')
 tap_transition('Buscar ubicación','Destino A')
 find('Destino B')
 def choose(label,exact=True):
  for _ in range(3):
   find(label,True,exact=exact)
   adb('shell','uiautomator','dump','/sdcard/ui.xml')
   tree=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
   if any(n.get('text')=='Confirmar punto' and n.get('enabled')=='true' for n in tree.iter('node')):break
  tap_transition('Confirmar punto','Iniciar ruta')
  tap_transition('Iniciar ruta','NAVEGACIÓN ACTIVA')
 choose('Destino A')
 find('Gira a la derecha')
 shot('navegar-interno-destino-buscado')
 share('https://maps.google.com/?q=-2.2%2C-79.8')
 find('Buscar destino')
 tap_transition('Buscar ubicación','Ubicación recibida',target_exact=False)
 choose('Ubicación recibida',False)
 find('Gira a la derecha')
 shot('navegar-interno-ubicacion-wa')
 share('https://maps.app.goo.gl/abc')
 find('Enlace reducido o sin punto exacto.')
 log=adb('logcat','-d','-s','MapProbe:I')
 for line in (b'navigation parser 26 cases PASS',b'current GPS accuracy/age/region seven checks PASS',b'manual route capability legacy denied',b'official pickup route internal, no write',b'only explicit boarding changes stage',b'selected destination internal no write',b'shared destination internal no write'):
  assert line in log,line
 before=log.count(b'destination internal no write')
 find('Buscar ubicación',True,exact=True)
 find('Enlace reducido o sin punto exacto.')
 assert adb('logcat','-d','-s','MapProbe:I').count(b'destination internal no write')==before
 shot('enlace-corto-no-resuelto')
 print('OK Navegar interno GPS oficial, búsqueda y WhatsApp confirmado, sin llamada ni cambio de estado fuera de abordaje explícito',flush=True)

def test_checkout_variants():
 for variant in ('cash','transfer','credit','different'):
  adb('shell','am','force-stop',app)
  adb('logcat','-c')
  adb('shell','am','instrument','-e','checkoutVariant',variant,app+'.test/com.movitour.driver.MapProbe')
  tap_transition('Cerrar carrera' if variant=='credit' else 'Cobrar y cerrar','FORMA DE PAGO')
  doc=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
  labels=[x.get('text','') for x in doc.iter('node')]
  assert labels.count('$4.00')==1,(variant,labels)
  if variant=='credit':
   assert 'No cobres al pasajero.' in labels and 'VOUCHER CORPORATIVO' in labels and 'TU TARIFA' in labels
   assert 'TARIFA A COBRAR' not in labels and '$9.99' not in labels
  elif variant=='different':
   assert 'TARIFA A COBRAR' in labels and 'TU TARIFA' in labels and labels.count('$5.50')==1
  else:
   assert 'TARIFA A COBRAR' in labels and 'TU TARIFA' not in labels
   assert ('EFECTIVO' if variant=='cash' else 'TRANSFERENCIA') in labels
  shot('cobro-una-cifra-'+variant)
 print('OK cobro igual efectivo/transferencia una cifra, crédito solo conductor, distintos con etiquetas, sin registro ni cierre',flush=True)

def test_arrival_template():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','arrivalFlow','yes',app+'.test/com.movitour.driver.MapProbe')
 # Fixture intentionally returns false for opening WhatsApp, so the draft fallback must appear.
 tap_transition('Notificar llegada','Mensaje de llegada')
 find('Hola, Kimberly.',exact=False)
 find('Copiar mensaje',exact=True)
 shot('notificar-llegada-borrador-10min')
 tap_transition('Cerrar','✓ Notificar llegada')
 # Reopening a draft intentionally may be repeated, but must not register a second wait.
 for _ in range(5):
  log=adb('logcat','-d','-s','MapProbe:I')
  if b'arrival draft exact 10 minutes not sent' in log:break
  time.sleep(1)
 assert log.count(b'arrival stage once')==1
 assert log.count(b'arrival draft exact 10 minutes not sent')==1
 assert log.count(b'arrival meter idle before WhatsApp')==1
 tap_transition('✓ Notificar llegada','Mensaje de llegada')
 find('Hola, Kimberly.',exact=False)
 find('Copiar mensaje',exact=True)
 tap_transition('Cerrar','✓ Notificar llegada')
 for _ in range(6):
  time.sleep(1)
  log=adb('logcat','-d','-s','MapProbe:I')
  if log.count(b'arrival draft exact 10 minutes not sent')>=2:break
 assert log.count(b'arrival stage once')==1 and log.count(b'arrival draft exact 10 minutes not sent')==2,log
 assert log.count(b'arrival meter idle before WhatsApp')==2
 assert b'arrival template first-name, formatting, URI roundtrip, same exact recipient' in log
 shot('notificar-llegada-10min')
 print('OK primer nombre, negrilla, 10 minutos, URI exacta, espera una sola vez y no envío',flush=True)

def test_route_footer():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','routeFooter','yes',app+'.test/com.movitour.driver.MapProbe')
 find('QA 320dp fuente 1.0')
 time.sleep(3)
 log=adb('logcat','-d','-s','MapProbe:I').decode()
 for w in (320,360,411):
  for scale in ('1.0','1.3'):
   for flag,labels in (('true',('Volver a detalles','Buscar dirección','Recalcular')),('false',('Volver a detalles','Recalcular'))):
    for label in labels:
     assert f'footer size={w} scale={scale} search={flag} label={label}' in log,(w,scale,flag,label,log)
 shot('footer-adaptable-320-360')
 adb('shell','input','swipe','540','1900','540','300','500')
 shot('footer-adaptable-411')
 print('OK 30 mediciones reales de Compose a 320/360/411dp y fuente 1.0/1.3, sin palabra cortada',flush=True)

def test_phone_approval():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','run-as',app,'rm','-f','files/qa-phone-mode')
 def run():
  result=sp.check_output(['adb','shell','am','instrument','-w','-e','phoneFlow','yes',app+'.test/com.movitour.driver.MapProbe'],timeout=180)
  print(result.decode(errors='replace'),flush=True)
  log=adb('logcat','-d','-s','MapProbe:I')
  assert b'PHONE QA PASS exact UI actions' in log and b'PHONE QA FAIL' not in log,log.decode(errors='replace')
  return log
 log=run()
 assert log.count(b'request synthetic #')==2
 assert b'server rejected, old number retained' in log and b'server approved, current changed' in log
 for name in ('telefono-pendiente','telefono-rechazado','telefono-aprobado'):
  open(name+'.png','wb').write(adb('exec-out','run-as',app,'cat','files/'+name+'.png'))
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','run-as',app,'sh','-c',"'echo legacy > files/qa-phone-mode'")
 log=run()
 assert b'legacy read only; no write' in log and b'request synthetic #' not in log
 open('telefono-legacy-solo-lectura.png','wb').write(adb('exec-out','run-as',app,'cat','files/telefono-legacy-solo-lectura.png'))
 adb('shell','run-as',app,'rm','-f','files/qa-phone-mode')
 print('OK teléfono vigente hasta aprobación, solicitud pendiente, rechazo y aprobación, legacy solo lectura, cero SMS/red externa',flush=True)

def test_eta_defaults():
 # Real Compose offer and available-list controls; only synthetic assignments.
 for scenario,minutes in [('popup',10),('popup',15),('list',20),('list',10)]:
  adb('shell','am','force-stop',app)
  adb('logcat','-c')
  adb('shell','run-as',app,'rm','-f','files/test-poll-unavailable')
  adb('shell','am','instrument','-e','etaScenario',scenario,'-e','etaExpected',str(minutes),app+'.test/com.movitour.driver.MapProbe')
  if scenario=='list':
   find('Disponibles',True,exact=True)
   find('TEST-001',exact=True)
  else:
   find('Nueva carrera',exact=True)
  find('Llegada: 10 min · por defecto',exact=True)
  labels={n.get('text','') for n in ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml')).iter('node')}
  assert {'15','20'} <= labels and '10' not in labels,labels
  assert b'ETA confirmed' not in adb('logcat','-d','-s','MapProbe:I')
  if minutes!=10:
   tap_transition(str(minutes),'Llegada: '+str(minutes)+' min')
  shot('eta-'+scenario+'-'+str(minutes))
  find('Aceptar por $8.00' if scenario=='popup' else 'Aceptar carrera',True,exact=True)
  for _ in range(10):
   log=adb('logcat','-d','-s','MapProbe:I')
   if ('ETA confirmed TEST-001 '+str(minutes)).encode() in log:break
   time.sleep(1)
  assert log.count(b'ETA confirmed TEST-001 ')==1 and ('ETA confirmed TEST-001 '+str(minutes)).encode() in log,log
  assert_no_driver_crash()
  assert b'Calle VIP: raw 0.45 / 1.98, final 2.50 / 5.95, legacy 4.03' in log
  print('OK ETA',scenario,minutes,flush=True)

def test_street_receipt():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','receiptFlow','yes',app+'.test/com.movitour.driver.MapProbe')
 find('Central · En camino',exact=True)
 find('Menú',tap=True,exact=True)
 find('Mis carreras · Central',exact=True)
 find('Último recibo · Calle',tap=True,exact=True)
 find('Recibo · Carrera Calle',exact=True)
 find('$8.31',exact=True)
 find('12.922 km',exact=True)
 find('PRUEBA · NO COBRAR · SIN VALOR FISCAL',exact=True)
 find('Compartir recibo',exact=True)
 shot('recibo-calle')
 data=adb('exec-out','run-as',app,'cat','cache/receipt-probe.png')
 assert data.startswith(b'\x89PNG\r\n\x1a\n') and struct.unpack('>II',data[16:24])==(900,1180)
 open('recibo-compartido.png','wb').write(data)
 find('Cerrar',tap=True,exact=True)
 find('Central · En camino',exact=True)
 find('TEST-CENTRAL-001',exact=True)
 log=adb('logcat','-d','-s','MapProbe:I')
 assert b'PNG 900x1180, content URI read-only' in log and b'Loaded synthetic saved Calle receipt' in log
 assert_no_driver_crash()
 print('OK receipt menu, exact data, sharing action, Central unchanged after dismissal',flush=True)

def test_customer_whatsapp():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','quickCustomer','yes',app+'.test/com.movitour.driver.MapProbe')
 find('✓ A bordo',exact=True)
 tap_transition('Chat','Clientes · WhatsApp')
 tap_transition('WhatsApp · Solicitante de prueba','Mensaje para el cliente',source_exact=False)
 # Compose may expose the enabled text child of a disabled Material button.
 # Exercise the actual blank tap and require it NOT to invoke the launch callback.
 find('Abrir WhatsApp con mensaje',tap=True,exact=True)
 find('Mensaje para el cliente',exact=True)
 assert b'customer WhatsApp draft verified attempt' not in adb('logcat','-d','-s','MapProbe:I')
 find('Mensaje para el cliente',tap=True,exact=True)
 adb('shell','input','text','Hola%scliente%s105')
 find('Hola cliente 105',exact=True)
 if b'mInputShown=true' in adb('shell','dumpsys','input_method'): adb('shell','input','keyevent','4')
 find('Abrir WhatsApp con mensaje',tap=True,exact=True)
 find('No se pudo abrir WhatsApp. Tu mensaje se conserva; vuelve a intentar.',exact=True)
 find('Hola cliente 105',exact=True)
 shot('chat-cliente-borrador')
 find('Abrir WhatsApp con mensaje',tap=True,exact=True)
 find('✓ A bordo',exact=True)
 log=adb('logcat','-d','-s','MapProbe:I')
 assert b'customer WhatsApp draft verified attempt 1' in log and b'customer WhatsApp draft verified attempt 2' in log
 assert b'customer text URI exact accents emoji line break reserved chars' in log
 assert_no_driver_crash()
 print('OK customer WhatsApp real home entry, typed draft retained on failure, exact recipient and text, no live send',flush=True)

def test_checkout_dictation():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','checkoutVariant','dictation',app+'.test/com.movitour.driver.MapProbe')
 tap_transition('Cerrar carrera','FORMA DE PAGO')
 # The dialog scrolls on compact phones. Scroll the real form if needed, never tap close.
 doc=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 if not any(n.get('content-desc')=='Dictar comentario' for n in doc.iter('node')):
  a,b,c,d=find('FORMA DE PAGO',exact=True)
  adb('shell','input','swipe',str((a+c)//2),str(d+300),str((a+c)//2),str(b+10),'400')
 find('Dictar comentario',tap=True,exact=True)
 find('No se pudo abrir el dictado. Tu comentario se conserva; puedes escribirlo o intentar otra vez.',exact=True)
 find('Dictar comentario',tap=True,exact=True)
 find('Dictado cancelado. Tu comentario se conserva.',exact=True)
 find('Dictar comentario',tap=True,exact=True)
 find('Comentario dictado',exact=True)
 find('Dictar comentario',tap=True,exact=True)
 find('El dictado supera el espacio disponible. Tu comentario se conserva.',exact=True)
 find('Comentario dictado',exact=True)
 find('Dictar comentario',tap=True,exact=True)
 find('Comentario dictado Alternativa de voz',exact=True)
 shot('cierre-dictado-seguro')
 log=adb('logcat','-d','-s','MapProbe:I')
 assert all(('checkout dictation synthetic attempt '+str(i)).encode() in log for i in range(1,6))
 assert b'native dictation fallback synthetic attempt 5' in log
 assert_no_driver_crash()
 print('OK cierre dictado falla, cancelacion, resultado exacto y limite; comentario conservado, sin cierre real',flush=True)

def test_central_receipt():
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','checkoutVariant','receipt',app+'.test/com.movitour.driver.MapProbe')
 find('✓ En destino',exact=True)
 time.sleep(2)
 tap_transition('Cerrar carrera','FORMA DE PAGO',max_attempts=8)
 # The exact confirmation button is distinct from the heading; click via fresh bounds.
 adb('shell','uiautomator','dump','/sdcard/ui.xml')
 tree=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 nodes=[n for n in tree.iter('node') if n.get('text')=='Cerrar carrera' and n.get('enabled')!='false' and n.get('clickable')=='true']
 if not nodes:
  nodes=[n for n in tree.iter('node') if n.get('text')=='Cerrar carrera' and n.get('enabled')!='false']
 assert nodes
 a,b,c,d=map(int,re.findall(r'\d+',nodes[-1].get('bounds')))
 adb('shell','input','tap',str((a+c)//2),str((b+d)//2))
 share_bounds=find('Compartir recibo',exact=True)
 close_bounds=find('Cerrar',exact=True)
 adb('shell','uiautomator','dump','/sdcard/ui.xml')
 tree=ET.fromstring(adb('exec-out','cat','/sdcard/ui.xml'))
 labels={n.get('text') for n in tree.iter('node') if n.get('text')}
 assert labels=={'Compartir recibo','Cerrar'},labels
 assert abs((share_bounds[0]+share_bounds[2])-(close_bounds[0]+close_bounds[2]))<=12, (share_bounds,close_bounds)
 assert share_bounds[3]<=close_bounds[1],(share_bounds,close_bounds)
 assert any(n.get('text')=='Compartir recibo' and n.get('enabled')!='false' for n in tree.iter('node')),labels
 shot('recibo-central')
 data=adb('exec-out','run-as',app,'cat','cache/central-receipt-probe.png')
 assert data.startswith(b'\x89PNG\r\n\x1a\n') and struct.unpack('>II',data[16:24])[0]==900
 open('recibo-central-compartido.png','wb').write(data)
 log=adb('logcat','-d','-s','MapProbe:I')
 assert log.count(b'central receipt confirmed synthetic close; no network')==1
 assert b'central receipt loaded after confirmed fixture closure' in log
 assert b'Central receipt verified PNG' in log
 assert_no_driver_crash()
 print('OK Central receipt only after confirmed closure, share option, PNG and payment privacy; no network',flush=True)

def test_history_totals():
 import datetime
 adb('shell','am','force-stop',app)
 adb('logcat','-c')
 adb('shell','am','instrument','-e','historyTotals','yes',app+'.test/com.movitour.driver.MapProbe')
 find('Mis carreras realizadas',exact=True)
 find('Total tarifa conductor',exact=True)
 today=datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=-5))).date()
 def check_period(label,count,amount,missing=True):
  find(label,tap=True,exact=True)
  find('Total tarifa conductor',exact=True)
  find(str(count)+(' carrera finalizada' if count==1 else ' carreras finalizadas'),exact=True)
  find(amount,exact=True)
  if missing: find('1 sin tarifa registrada',exact=True)
 check_period('Hoy',2,'$4.00')
 # Two fixture rows can fall on the same calendar date at a month/year boundary.
 # Weekly totals must count both when their dates are in the current Monday–Sunday week.
 week_start=today-datetime.timedelta(days=today.weekday())
 yesterday=today-datetime.timedelta(days=1)
 previous_month_last=today.replace(day=1)-datetime.timedelta(days=1)
 fixtures=[(today,400),(today,0),(yesterday,670),(previous_month_last,825)]
 weekly=[cents for day,cents in fixtures if day>=week_start]
 check_period('Esta semana',len(weekly),'$'+format(sum(weekly)/100,'.2f'))
 check_period('Este mes',3 if today.day>1 else 2,'$10.70' if today.day>1 else '$4.00')
 shot('historial-total-mes')
 check_period('Historial anterior',2 if today.day==1 else 1,'$14.95' if today.day==1 else '$8.25',False)
 log=adb('logcat','-d','-s','MapProbe:I')
 assert b'history totals exact cents, finalized only, missing and empty verified' in log
 assert_no_driver_crash()
 print('OK filtros Hoy/Semana/Mes/Anterior; total conductor exacto y sin anuladas',flush=True)

errors=[]
all_tests=[("Selector Navegar y ubicación compartida",test_navigation_choice),("Relanzamiento repetido: primer y segundo plano",test_relaunch),("Liberación activa antes de abordar",test_active_assignment_release),("Programadas: regla de 50 y liberación sin cancelar",test_scheduled_assignment),("Seguridad: 911 y chat interno",test_driver_safety),("Aviso, aceptación y cierre",test_offer_and_checkout),("Controles visibles con GPS en pantalla compacta",test_compact_controls),("Mapa, GPS y navegación",test_map_and_navigation),("Ver oferta: primer y segundo plano",test_alert_handoff),("Ruta: iniciar y recalcular sin volver a preinicio",test_route_recalculate)]
for name,test in ([("Historial: totales por filtro",test_history_totals),("Dictado al cerrar carrera",test_checkout_dictation),("Recibo Central compartible",test_central_receipt),("WhatsApp cliente: borrador exacto y reintento",test_customer_whatsapp),("Recibo Calle separado de Central",test_street_receipt),("Aceptar 10 min por defecto, 15/20 opcionales",test_eta_defaults),("VIPER inicia al notificar llegada",test_arrival_template),("Cambio de teléfono con aprobación",test_phone_approval),("GPS actual y pin interno, búsqueda y WhatsApp",test_navigation_choice),("Mapa activo y marcador centrado",test_compact_controls)] if "--phone-only" in sys.argv else [("GPS actual y pin interno, búsqueda y WhatsApp",test_navigation_choice),("Mapa activo y marcador centrado",test_compact_controls),("Footer responsivo",test_route_footer),("Ruta iniciar y recalcular",test_route_recalculate)] if '--pin-only' in sys.argv else [("Footer responsivo",test_route_footer),("Mapa activo completo y controles compactos",test_compact_controls),("Navegación interna",test_navigation_choice),("Ruta iniciar y recalcular",test_route_recalculate),("Cobro según contrato",test_checkout_variants)] if '--visual-only' in sys.argv else [("Navegación interna y ubicación compartida",test_navigation_choice),("Cobro una cifra según contrato",test_checkout_variants),("Notificar llegada plantilla 10min",test_arrival_template),("Ruta: iniciar y recalcular",test_route_recalculate),("Relanzamiento repetido",test_relaunch),("Ver oferta normal",test_alert_handoff)] if '--navigation-only' in sys.argv else all_tests):
 try:
  test()
  print("PASS",name,flush=True)
 except Exception as exc:
  import traceback
  traceback.print_exc()
  print(adb('logcat','-b','crash','-d').decode(errors='replace'),flush=True)
  print(adb('logcat','-d','-s','MapProbe:I').decode(errors='replace'),flush=True)
  errors.append(name)
  print("FAIL",name,str(exc),flush=True)
 finally:
  adb('shell','am','force-stop',app)
if errors:
 raise SystemExit("Pruebas pendientes: "+", ".join(errors))
# Separate synthetic conversation to verify header and composer while the IME is open.
adb('shell','settings','put','secure','show_ime_with_hard_keyboard','1')
try:
 if '--navigation-only' not in sys.argv and '--visual-only' not in sys.argv and '--pin-only' not in sys.argv and '--phone-only' not in sys.argv: sp.check_call(['python3','android-driver/tests/probe-chat-ime.py'])
finally:
 adb('shell','settings','delete','secure','show_ime_with_hard_keyboard')
 adb('shell','am','force-stop',app)
