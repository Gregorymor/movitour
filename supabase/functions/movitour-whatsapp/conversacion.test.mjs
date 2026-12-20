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

test('encomienda pide recogida y entrega y solo crea solicitud tras confirmar', () => {
  const ruta = ['encomienda', 'Av. Quito', 'puerta azul', 'Terminal Terrestre'];
  const resumen = simular(...ruta);
  assert.equal(resumen.solicitud, undefined);
  assert.match(resumen.respuesta, /disponibilidad y el precio/);
  const resultado = simular(...ruta, 'CONFIRMAR');
  assert.equal(resultado.solicitud.tipo, 'encomienda');
  assert.equal(resultado.solicitud.origen, 'AV. QUITO');
  assert.equal(resultado.solicitud.destino, 'TERMINAL TERRESTRE');
  assert.equal(resultado.solicitud.referencia, 'PUERTA AZUL');
  assert.equal('precio' in resultado.solicitud, false);
  assert.match(resultado.respuesta, /aún no está reservado/);
  assert.equal(simular(...ruta, 'CONFIRMAR', 'CONFIRMAR').solicitud, undefined);
});
test('encomienda guarda GPS y permite omitir la referencia', () => {
  const g = { ubicacion: { latitude: -2.15, longitude: -79.88 } };
  const v = simular('Encomiendas', g, 'OMITIR', 'Centro', 'confirmar').solicitud;
  assert.deepEqual(v.gps, { lat: -2.15, lon: -79.88 });
  assert.equal(v.referencia, null);
});
test('encomienda no registra canceladas, mantiene atención humana y exige destino válido', () => {
  const ruta = ['ENCOMIENDA', 'Av. Quito', 'OMITIR', 'Terminal'];
  assert.equal(simular(...ruta, 'CANCELAR', 'CONFIRMAR').solicitud, undefined);
  assert.equal(simular(...ruta, 'ASESOR').solicitud.tipo, 'asesor');
  assert.equal(simular('ENCOMIENDA', 'Av. Quito', 'OMITIR', 'x').sesion.paso, 'destino');
});
