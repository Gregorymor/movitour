const menu = 'Hola, soy Sofi, asistente de Movitour. Escribe TAXI para solicitar una carrera, ENCOMIENDA para un envío o ASESOR para pedir atención humana.';
const pedirOrigen = 'Envíame la dirección de origen o comparte tu ubicación de WhatsApp.';
const pedirDestino = '¿Cuál es la dirección de destino?';
const pedirHora = '¿Para cuándo necesitas el taxi? Escribe AHORA o una fecha y hora como 20/12/2026 14:30 (hora de Ecuador continental).';

export function responder(sesion, mensaje, ahora = new Date()) {
  const texto = String(mensaje.texto ?? '').trim();
  const comando = texto.toLocaleUpperCase('es-EC');
  const paso = sesion.paso;
  const continuar = (nuevoPaso, respuesta, datos = {}) => ({
    sesion: { ...sesion, ...datos, paso: nuevoPaso }, respuesta
  });

  if (comando === 'ASESOR') {
    return { sesion: {}, solicitud: { tipo: 'asesor' }, respuesta: 'Registré tu solicitud de atención. Un operador de Movitour revisará tu mensaje.' };
  }
  if (comando === 'CANCELAR') return { sesion: {}, respuesta: 'Cancelé esta conversación. ' + menu };
  if (comando === 'TAXI') return { sesion: { paso: 'origen' }, respuesta: pedirOrigen };
  if (comando === 'ENCOMIENDA' || comando === 'ENCOMIENDAS') {
    return { sesion: { paso: 'origen', tipo: 'encomienda' }, respuesta: '¿Dónde recogemos la encomienda? Envía la dirección o comparte la ubicación.' };
  }
  if (paso === 'origen') {
    const { latitude: lat, longitude: lon } = mensaje.ubicacion ?? {};
    if (Number.isFinite(lat) && Math.abs(lat) <= 90 && Number.isFinite(lon) && Math.abs(lon) <= 180) {
      return continuar('referencia', 'Escribe una referencia del origen o responde OMITIR.', {
        origen: 'UBICACIÓN COMPARTIDA POR WHATSAPP', gps: { lat, lon }
      });
    }
    if (texto.length < 3 || texto.length > 150) return continuar(paso, sesion.tipo === 'encomienda' ? 'Envía la dirección de recogida o comparte la ubicación.' : pedirOrigen);
    return continuar('referencia', 'Escribe una referencia del origen o responde OMITIR.', { origen: comando });
  }
  if (paso === 'referencia') {
    if (!texto || texto.length > 150) return continuar(paso, 'Escribe una referencia de hasta 150 caracteres o responde OMITIR.');
    return continuar('destino', pedirDestino, { referencia: comando === 'OMITIR' ? null : comando });
  }
  if (paso === 'destino') {
    if (texto.length < 3 || texto.length > 150) return continuar(paso, pedirDestino);
    if (sesion.tipo === 'encomienda') {
      return continuar('confirmar', [
        'Revisa tu solicitud de encomienda.',
        'Recogida: ' + sesion.origen,
        ...(sesion.referencia ? ['Referencia: ' + sesion.referencia] : []),
        'Entrega: ' + comando,
        'El equipo revisará la disponibilidad y el precio. Responde CONFIRMAR para enviarla o CANCELAR para salir.'
      ].join('\n'), { destino: comando });
    }
    return continuar('hora', pedirHora, { destino: comando });
  }
  if (paso === 'hora') {
    const fecha = comando === 'AHORA' ? null : leerFecha(texto);
    if (comando !== 'AHORA' && (!fecha || fecha <= ahora)) return continuar(paso, 'Indica una fecha y hora futuras. ' + pedirHora);
    const hora = fecha ? fecha.toISOString() : null;
    return continuar('confirmar', [
      'Revisa tu solicitud de Movitour.',
      'Origen: ' + sesion.origen,
      ...(sesion.referencia ? ['Referencia: ' + sesion.referencia] : []),
      'Destino: ' + sesion.destino,
      'Hora: ' + (fecha ? texto : 'LO ANTES POSIBLE'),
      'Responde CONFIRMAR para enviar o CANCELAR para salir.'
    ].join('\n'), { hora });
  }
  if (paso === 'confirmar') {
    if (comando !== 'CONFIRMAR') return continuar(paso, 'Responde CONFIRMAR para enviar o CANCELAR para salir.');
    if (sesion.tipo === 'encomienda') {
      const { origen, referencia, gps, destino } = sesion;
      if (!origen || !destino) return { sesion: {}, respuesta: 'Faltan datos. Escribe ENCOMIENDA para comenzar de nuevo.' };
      return {
        sesion: {}, solicitud: { tipo: 'encomienda', origen, referencia, gps, destino },
        respuesta: 'Recibimos tu solicitud de encomienda. El equipo de Movitour confirmará disponibilidad y precio. El envío aún no está reservado.'
      };
    }
    if (sesion.hora && new Date(sesion.hora) <= ahora) return continuar('hora', pedirHora);
    const { origen, referencia, gps, destino, hora } = sesion;
    return {
      sesion: {}, solicitud: { tipo: 'taxi', origen, referencia, gps, destino, hora },
      respuesta: 'Recibimos tu solicitud. Movitour revisará la disponibilidad y te confirmará la asignación.'
    };
  }
  return { sesion: {}, respuesta: menu };
}

function leerFecha(texto) {
  const partes = /^(\d{2})\/(\d{2})\/(\d{4}) (\d{2}):(\d{2})$/.exec(texto);
  if (!partes) return null;
  const [, dia, mes, anio, hora, minuto] = partes;
  const local = anio + '-' + mes + '-' + dia + 'T' + hora + ':' + minuto + ':00';
  const fecha = new Date(local + '-05:00');
  if (Number.isNaN(fecha.getTime())) return null;
  return new Date(fecha.getTime() - 5 * 3600000).toISOString().startsWith(local) ? fecha : null;
}
