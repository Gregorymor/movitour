/**
 * Integración aislada para el portal de conductores.
 * Usa la sesión existente de Supabase Auth; nunca acepta conductor_id desde la UI.
 * No implementa recargas, pagos ni escrituras.
 */
const dinero = (centavos) => {
  if (!Number.isSafeInteger(centavos)) throw new Error('Saldo inválido');
  return new Intl.NumberFormat('es-EC', { style: 'currency', currency: 'USD' }).format(centavos / 100);
};

const texto = (tag, contenido, clase = '') => {
  const nodo = document.createElement(tag);
  nodo.textContent = contenido;
  if (clase) nodo.className = clase;
  return nodo;
};

export async function cargarMiBilletera({ supabase, contenedor }) {
  if (!supabase || typeof supabase.rpc !== 'function') throw new Error('Falta cliente Supabase autenticado');
  if (!contenedor || typeof contenedor.replaceChildren !== 'function') throw new Error('Falta contenedor');
  contenedor.replaceChildren(texto('p', 'Consultando saldo…'));
  try {
    const { data, error } = await supabase.rpc('consultar_mi_billetera');
    if (error) throw error;
    if (!data || data.moneda !== 'USD') throw new Error('Respuesta inválida');
    const pagado = Number(data.saldo_pagado_centavos);
    const promocional = Number(data.saldo_promocional_centavos);
    if (![pagado, promocional].every(Number.isSafeInteger)) throw new Error('Saldo inválido');
    const cabecera = texto('h2', 'Mi billetera Movitour');
    const aviso = texto('p', 'Entorno de pruebas. No permite dinero real ni descuentos efectivos.', 'billetera-aviso');
    const principal = texto('p', 'Saldo recargado: ' + dinero(pagado));
    const promo = texto('p', 'Beneficios: ' + dinero(promocional));
    const titulo = texto('h3', 'Últimos movimientos');
    const lista = document.createElement('ul');
    const movimientos = Array.isArray(data.movimientos) ? data.movimientos : [];
    for (const mov of movimientos.slice(0, 30)) {
      const cantidad = Number(mov.delta_centavos);
      if (!Number.isSafeInteger(cantidad)) continue;
      lista.append(texto('li', [mov.tipo, dinero(cantidad), new Date(mov.creado_en).toLocaleDateString('es-EC')].join(' · ')));
    }
    if (!movimientos.length) lista.append(texto('li', 'Todavía no existen movimientos.'));
    contenedor.replaceChildren(cabecera, aviso, principal, promo, titulo, lista);
    return { pagado, promocional, movimientos: movimientos.length };
  } catch {
    // Evitar revelar errores internos o datos privados en la interfaz.
    contenedor.replaceChildren(texto('p', 'No fue posible consultar tu billetera. Comprueba la sesión y vuelve a intentar.', 'billetera-error'));
    return null;
  }
}
