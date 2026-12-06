import assert from 'node:assert/strict';
import { test } from 'node:test';
import { responder } from './conversacion.mjs';

const ahora = new Date('2026-12-06T04:00:00Z');

function simular(...mensajes) {
  return mensajes.reduce((anterior, mensaje) => responder(
    anterior.sesion, typeof mensaje === 'string' ? { texto: mensaje } : mensaje, ahora
  ), { sesion: {} });
}

test('solicita confirmación y registra una carrera con origen GPS', () => {
  const ruta = ['TAXI', { ubicacion: { latitude: -2.15, longitude: -79.88 } }, 'puerta norte', 'Aeropuerto', 'AHORA'];
  assert.equal(simular(...ruta).solicitud, undefined);
  assert.deepEqual(simular(...ruta, 'CONFIRMAR').solicitud, {
    tipo: 'taxi', origen: 'UBICACIÓN COMPARTIDA POR WHATSAPP', gps: { lat: -2.15, lon: -79.88 },
    referencia: 'PUERTA NORTE', destino: 'AEROPUERTO', hora: null
  });
});

test('valida fecha de calendario, rechaza fechas pasadas e interpreta UTC−5', () => {
  const ruta = ['taxi', 'Av. Quito', 'omitir', 'Mall del Sol'];
  for (const invalida of ['31/02/2027 14:30', '04/12/2026 20:00', '21/12/2026 24:00']) {
    assert.equal(simular(...ruta, invalida, 'confirmar').sesion.paso, 'hora');
  }
  assert.equal(simular(...ruta, '21/12/2026 14:30', 'confirmar').solicitud.hora, '2026-12-21T19:30:00.000Z');
});

test('cancela una conversación o deriva a atención humana desde cualquier paso', () => {
  assert.deepEqual(simular('taxi', 'cancelar', 'confirmar').sesion, {});
  assert.deepEqual(simular('taxi', 'asesor').solicitud, { tipo: 'asesor' });
});
