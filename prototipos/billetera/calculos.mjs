// Cálculos puros para el simulador; NO ejecutan débitos ni pagos.
export function centavos(valor) {
  if (typeof valor !== 'string' || !/^(0|[1-9]\d*)(\.\d{1,2})?$/.test(valor)) throw new Error('Importe inválido');
  const [entero, decimales=''] = valor.split('.');
  const total=BigInt(entero)*100n+BigInt(decimales.padEnd(2,'0'));
  if (total>BigInt(Number.MAX_SAFE_INTEGER)) throw new Error('Importe fuera de rango');
  return Number(total);
}
export function comisionCentavos(baseCentavos, porcentaje=10) {
  if (!Number.isSafeInteger(baseCentavos) || baseCentavos<0 || !Number.isFinite(porcentaje) || porcentaje<0 || porcentaje>100) throw new Error('Datos inválidos');
  // Aritmética decimal: redondeo comercial al centavo (mitades hacia arriba).
  const tasa=String(porcentaje);
  if (!/^(0|[1-9]\d*)(\.\d{1,4})?$/.test(tasa)) throw new Error('Precisión de porcentaje no soportada');
  const [entero,fraccion='']=tasa.split('.');
  const unidades=BigInt(entero)*10000n+BigInt(fraccion.padEnd(4,'0'));
  const resultado=(BigInt(baseCentavos)*unidades+500000n)/1000000n;
  if (resultado>BigInt(Number.MAX_SAFE_INTEGER)) throw new Error('Resultado fuera de rango');
  return Number(resultado);
}
export function saldoFinal(saldoCentavos, cargoCentavos) {
  if (![saldoCentavos,cargoCentavos].every(x=>Number.isSafeInteger(x)&&x>=0)) throw new Error('Saldo o cargo inválido');
  if (cargoCentavos>saldoCentavos) throw new Error('Saldo insuficiente');
  return saldoCentavos-cargoCentavos;
}
