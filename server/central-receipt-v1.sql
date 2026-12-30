-- A read-only, exact completed service receipt; no updates or closure here.
create function movitour_privado.viper_recibo_central_v1(p_viaje uuid)
returns jsonb language sql stable security definer set search_path to ''
as $fn$
  select jsonb_build_object(
    'id', o.id, 'numero', o.numero_servicio, 'fecha', o.fecha_servicio,
    'fin', c.cierre, 'pasajero', e.nombre, 'origen', o.origen, 'destino', o.destino,
    'unidad', v.numero_unidad, 'prueba', coalesce(o.es_prueba,false),
    'pago', case
      when c.pago_directo_confirmado is true and c.monto_confirmado > 0 then 'efectivo_confirmado'
      when (r.resumen->>'directo')::boolean is true and r.resumen->>'forma_pago'='transferencia' then 'transferencia'
      when o.forma_pago in ('corporativo','mensual_factura') then 'corporativo'
      else 'sin_cobro_confirmado' end,
    'importe', case
      when c.pago_directo_confirmado is true and c.monto_confirmado > 0 then c.monto_confirmado
      when (r.resumen->>'directo')::boolean is true and r.resumen->>'forma_pago'='transferencia'
        then (r.resumen->>'monto')::numeric
      else null end)
  from public.operaciones o
  join movitour_privado.viper_cierre_conductor c on c.operacion=o.id and c.conductor=o.conductor_id
  left join public.empleados e on e.id=o.empleado_id
  left join public.vehiculos v on v.id=o.vehiculo_id
  cross join lateral (select movitour_privado.viper_resumen_cobro(o) as resumen) r
  where auth.uid() is not null and o.id=p_viaje and o.estado='finalizada'
    and c.cierre is not null and movitour_privado.es_conductor_activo_asignado(o.conductor_id)
$fn$;
revoke all on function movitour_privado.viper_recibo_central_v1(uuid) from public, anon, authenticated;
grant execute on function movitour_privado.viper_recibo_central_v1(uuid) to authenticated;
create function public.viper_recibo_central_v1(p_viaje uuid)
returns jsonb language sql stable security invoker set search_path to ''
as $fn$ select movitour_privado.viper_recibo_central_v1(p_viaje) $fn$;
revoke all on function public.viper_recibo_central_v1(uuid) from public, anon, authenticated;
grant execute on function public.viper_recibo_central_v1(uuid) to authenticated;
