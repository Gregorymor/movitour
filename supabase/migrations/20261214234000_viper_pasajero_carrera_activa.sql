-- Viper only. Phase and assignment are checked on the server, not in the app.
begin;
create function movitour_privado.pasajero_carrera_activa(p_viaje uuid)
returns jsonb
language sql stable security definer set search_path = ''
as $fn$
    select pg_catalog.jsonb_build_object(
        'nombre', coalesce(nullif(pg_catalog.btrim(pg_catalog.concat_ws(' ', nullif(pg_catalog.btrim(e.nombres), ''), nullif(pg_catalog.btrim(e.apellidos), ''))), ''), nullif(pg_catalog.btrim(e.nombre), '')),
        'telefono', nullif(pg_catalog.btrim(e.telefono), ''),
        'origen', o.origen,
        'referencia', o.referencia_origen,
        'gps', o.gps_origen
    )
    from public.operaciones o
    left join public.empleados e on e.id = o.empleado_id
    where o.id = p_viaje
      and o.estado in ('aceptada', 'en_curso')
      and movitour_privado.es_conductor_activo_asignado(o.conductor_id);
$fn$;
revoke all on function movitour_privado.pasajero_carrera_activa(uuid) from public, anon, authenticated;
grant execute on function movitour_privado.pasajero_carrera_activa(uuid) to authenticated;

create function public.viper_pasajero_carrera_activa(p_viaje uuid)
returns jsonb
language sql stable security invoker set search_path = ''
as $fn$
    select movitour_privado.pasajero_carrera_activa(p_viaje);
$fn$;
revoke all on function public.viper_pasajero_carrera_activa(uuid) from public, anon, authenticated;
grant execute on function public.viper_pasajero_carrera_activa(uuid) to authenticated;
commit;
