/**
 * Billetera Movitour - interfaz de conductor (solo pruebas).
 * Integración: mountBilletera(elemento, supabaseClient) con sesión autenticada.
 * NO acredita dinero real. No contiene claves privadas ni service_role.
 */
const usd = cents => new Intl.NumberFormat('es-EC', {style:'currency',currency:'USD'}).format(Number(cents || 0) / 100);
const fecha = value => value ? new Intl.DateTimeFormat('es-EC',{dateStyle:'medium',timeStyle:'short'}).format(new Date(value)) : '—';
const el = (tag,cls,text) => { const x=document.createElement(tag); if(cls)x.className=cls;if(text!==undefined)x.textContent=String(text);return x; };
function append(parent,...nodes){parent.append(...nodes);return parent;}
export function mountBilletera(container, supabase) {
  if (!container || !supabase || typeof supabase.rpc!=='function') throw new Error('Contenedor y cliente Supabase requeridos');
  let active=true, busy=false;
  container.replaceChildren();
  const root=el('section','mv-wallet');
  const heading=el('header','mv-wallet__head');
  append(heading,el('h2','', 'Billetera Movitour'),el('p','', 'Ambiente de pruebas · Sin movimientos de dinero real'));
  const banner=el('p','mv-wallet__status','Cargando información…');banner.setAttribute('role','status');
  const summary=el('div','mv-wallet__summary');
  const paid=el('strong','mv-wallet__amount','—'),promo=el('strong','mv-wallet__amount','—');
  append(summary,append(el('div','mv-wallet__tile'),el('span','','Saldo registrado'),paid),
                 append(el('div','mv-wallet__tile'),el('span','','Beneficios promocionales'),promo));
  const form=el('form','mv-wallet__form');
  const label=el('label','', 'Solicitar recarga de demostración (USD)');
  const field=el('input','');field.type='number';field.min='1';field.max='1000';field.step='0.01';field.placeholder='Ejemplo: 10.00';field.required=true;
  const send=el('button','','Solicitar recarga');send.type='submit';
  append(label,field);append(form,label,send);
  const movements=el('div','mv-wallet__history'),requests=el('div','mv-wallet__history');
  append(root,heading,banner,summary,form,el('h3','','Últimos movimientos'),movements,el('h3','','Solicitudes de recarga'),requests);
  container.append(root);
  function drawRows(target, rows, kind){
    target.replaceChildren();
    if(!Array.isArray(rows)||!rows.length){target.append(el('p','', 'Sin registros todavía.'));return;}
    for(const x of rows){
      const amount=kind==='mov' ? x.delta_centavos : x.importe_centavos;
      const name=kind==='mov' ? (x.tipo||'Movimiento') : ('Recarga · '+(x.estado||'pendiente'));
      const detail=kind==='mov'?x.creado_en:x.solicitada_en;
      const row=el('div','mv-wallet__row');
      append(row,append(el('div',''),el('strong','',name),el('small','',fecha(detail))),el('span','',usd(amount)));
      target.append(row);
    }
  }
  async function refresh(){
    banner.textContent='Consultando saldo…';
    const {data,error}=await supabase.rpc('consultar_mi_billetera');
    if(!active)return;
    if(error){banner.textContent='No se pudo consultar la billetera. Comprueba tu acceso como conductor.';return;}
    paid.textContent=usd(data?.saldo_pagado_centavos);
    promo.textContent=usd(data?.saldo_promocional_centavos);
    drawRows(movements,data?.movimientos,'mov');
    drawRows(requests,data?.solicitudes_recarga,'req');
    banner.textContent='Solo simulación: las solicitudes no generan pagos ni recargas automáticas.';
  }
  const onSubmit=async ev=>{
    ev.preventDefault();if(busy)return;
    const value=field.value.trim();
    if(!/^\d+(?:\.\d{1,2})?$/.test(value)){banner.textContent='Ingresa un importe válido con máximo dos decimales.';return;}
    const cents=Math.round(Number(value)*100);
    if(!Number.isSafeInteger(cents)||cents<100||cents>100000){banner.textContent='El importe permitido es de USD 1 a USD 1.000.';return;}
    busy=true;send.disabled=true;banner.textContent='Registrando solicitud de demostración…';
    try {
      const key='w'+crypto.randomUUID().replaceAll('-','');
      const {error}=await supabase.rpc('solicitar_recarga_billetera',{p_importe_centavos:cents,p_clave_solicitud:key});
      if(!active)return;
      if(error){banner.textContent='No se pudo registrar la solicitud: '+error.message;return;}
      field.value='';await refresh();
    } catch {if(active)banner.textContent='Error de conexión. Verifica antes de reintentar.';}
    finally{busy=false;if(active)send.disabled=false;}
  };
  form.addEventListener('submit',onSubmit);
  refresh().catch(()=>{if(active)banner.textContent='Error de conexión al consultar la billetera.';});
  return {refresh,destroy(){active=false;form.removeEventListener('submit',onSubmit);container.replaceChildren();}};
}
