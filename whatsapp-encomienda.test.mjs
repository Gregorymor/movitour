import test from 'node:test';
import assert from 'node:assert/strict';
import {responder} from './supabase/functions/movitour-whatsapp/conversacion.mjs';
import {agregarBandejaWhatsApp} from './whatsapp-despacho.mjs';

test('la bandeja muestra encomienda originada en la conversación, sin crear taxi ni calcular tarifa', async () => {
  class Element {
    children = [];
    append(...children) { this.children.push(...children); }
    replaceChildren(...children) { this.children = children; }
    setAttribute() {}
    addEventListener() {}
  }
  const input = [
    {texto:'ENCOMIENDA'}, {ubicacion:{latitude:-2.15,longitude:-79.88}},
    {texto:'Puerta de prueba'}, {texto:'Terminal de prueba'}, {texto:'CONFIRMAR'},
  ];
  let estado = {sesion:{}};
  for (const item of input) estado = responder(estado.sesion,item);
  assert.equal(estado.solicitud.tipo,'encomienda');
  globalThis.document = {createElement:()=>new Element()};
  let panel;
  const form = {before: el=>{panel = el;}};
  let called = '';
  const sb = {from(name) {called = name;return {select(){return this;},eq(field,value){
    assert.equal(field,'atendida');assert.equal(value,false);return this;
  },order(){return this;},async limit(){return {data:[{
    id:1,telefono:'00000000000',creada:'2026-12-20T19:00:00Z',datos:estado.solicitud,
  }]};}};}};
  agregarBandejaWhatsApp(sb,form);
  await panel.children[1].onclick();
  assert.equal(called,'whatsapp_solicitudes');
  const fila = panel.children[3].children[0];
  const detalle = fila.children[0];
  assert.match(detalle.children[0].textContent,/Encomienda · Por revisar/);
  assert.match(detalle.children[0].textContent,/TERMINAL DE PRUEBA/);
  assert.match(detalle.children[0].textContent,/PUERTA DE PRUEBA/);
  assert.match(detalle.children[0].textContent,/Precio por confirmar/);
  assert.equal(fila.children.length,2);
  assert.equal(fila.children[1].textContent,'Marcar atendida');
  assert.equal(detalle.children.at(-1).textContent,'Ver origen GPS');
});
