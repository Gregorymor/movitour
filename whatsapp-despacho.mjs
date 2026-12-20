export function agregarBandejaWhatsApp(sb, formulario) {
  const panel = document.createElement('details');
  const titulo = document.createElement('summary');
  titulo.textContent = 'Solicitudes de WhatsApp';
  const actualizar = document.createElement('button');
  actualizar.textContent = 'Actualizar solicitudes';
  actualizar.type = 'button';
  actualizar.className = 'secondary';
  const estado = document.createElement('p');
  estado.setAttribute('role', 'status');
  const lista = document.createElement('div');
  panel.append(titulo, actualizar, estado, lista);
  formulario.before(panel);

  async function cargar() {
    actualizar.disabled = true;
    estado.textContent = 'Consultando solicitudes…';
    try {
      const { data, error } = await sb.from('whatsapp_solicitudes')
        .select('id,telefono,datos,creada').eq('atendida', false)
        .order('creada').order('id').limit(51);
      if (error) throw error;
      lista.replaceChildren();
      if (data.length > 50) estado.textContent = 'Mostrando las primeras 50 solicitudes pendientes.';
      else estado.textContent = data.length ? '' : 'No hay solicitudes pendientes.';
      for (const solicitud of data.slice(0, 50)) mostrar(solicitud);
    } catch {
      estado.textContent = 'No se pudieron consultar las solicitudes de WhatsApp.';
    } finally {
      actualizar.disabled = false;
    }
  }

  function mostrar({ id, datos, telefono, creada }) {
    const fila = document.createElement('div');
    fila.className = 'row';
    const descripcion = document.createElement('div');
    const fecha = new Intl.DateTimeFormat('es-EC', {
      dateStyle: 'short', timeStyle: 'short', timeZone: 'America/Guayaquil'
    });
    const hora = datos.hora ? fecha.format(new Date(datos.hora)) : 'Lo antes posible';
    const texto = document.createElement('p');
    texto.textContent = datos.tipo === 'encomienda'
      ? ['Encomienda · Por revisar', datos.origen + ' → ' + datos.destino, datos.referencia, 'Precio por confirmar'].filter(Boolean).join(' · ')
      : datos.tipo === 'asesor'
      ? 'Atención humana solicitada'
      : [datos.origen + ' → ' + datos.destino, datos.referencia, hora].filter(Boolean).join(' · ');
    const contacto = document.createElement('a');
    contacto.href = 'https://wa.me/' + encodeURIComponent(telefono);
    contacto.target = '_blank';
    contacto.rel = 'noopener noreferrer';
    contacto.textContent = '+' + telefono;
    descripcion.append(texto, contacto, ' · Recibida ' + fecha.format(new Date(creada)));
    if (datos.gps) {
      const mapa = document.createElement('a');
      mapa.href = 'https://www.google.com/maps/search/?api=1&query=' + encodeURIComponent(datos.gps.lat + ',' + datos.gps.lon);
      mapa.target = '_blank';
      mapa.rel = 'noopener noreferrer';
      mapa.textContent = 'Ver origen GPS';
      descripcion.append(' · ', mapa);
    }
    fila.append(descripcion);
    if (datos.tipo === 'taxi') {
      const usar = document.createElement('button');
      usar.type = 'button';
      usar.className = 'secondary';
      usar.textContent = 'Cargar ruta en despacho';
      usar.onclick = () => {
        formulario.elements.valor_cliente.value = '';
        formulario.elements.valor_conductor.value = '';
        for (const campo of ['origen', 'destino']) {
          const selector = formulario.elements[campo];
          selector.value = '__nuevo__';
          selector.dispatchEvent(new Event('change'));
          const input = formulario.querySelector('#nuevo_' + campo);
          input.value = campo === 'origen' && datos.gps
            ? `GPS ${datos.gps.lat}, ${datos.gps.lon}`
            : datos[campo];
          input.dispatchEvent(new Event('input'));
        }
        const ahora = Date.now();
        const solicitada = datos.hora ? Date.parse(datos.hora) : NaN;
        const programada = solicitada > ahora ? solicitada : ahora + 10 * 60000;
        const horaLocal = new Date(programada - 5 * 3600000).toISOString();
        formulario.elements.fecha_carrera.value = horaLocal.slice(0, 10);
        formulario.elements.hora_carrera.value = horaLocal.slice(11, 16);
        estado.textContent = 'Ruta cargada. Revisa la fecha y selecciona el pasajero y el conductor en el formulario.';
        formulario.scrollIntoView({ block: 'start' });
      };
      fila.append(usar);
    }
    const atender = document.createElement('button');
    atender.type = 'button';
    atender.className = 'secondary';
    atender.textContent = 'Marcar atendida';
    atender.onclick = async () => {
      atender.disabled = true;
      const { error } = await sb.from('whatsapp_solicitudes').update({ atendida: true }).eq('id', id);
      if (error) {
        estado.textContent = 'No se pudo marcar la solicitud como atendida.';
        atender.disabled = false;
        return;
      }
      await cargar();
    };
    fila.append(atender);
    lista.append(fila);
  }
  actualizar.onclick = cargar;
  panel.addEventListener('toggle', () => {
    if (panel.open && !actualizar.disabled) cargar();
  });
}
