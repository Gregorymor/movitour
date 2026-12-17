-- Release only the authenticated driver's accepted assignment, before boarding.
create table movitour_privado.viper_liberaciones_activas (
    id bigint generated always as identity primary key,
    viaje uuid not null,
    conductor uuid not null,
    actor uuid not null,
    motivo text not null,
    liberada_en timestamptz not null default now()
);
alter table movitour_privado.viper_liberaciones_activas enable row level security;
revoke all on table movitour_privado.viper_liberaciones_activas from public, anon, authenticated;

create function public.viper_liberar_mi_asignacion_activa(p_viaje uuid, p_motivo text)
returns boolean language plpgsql security definer set search_path to '' as $$
declare
    c uuid := movitour_privado.viper_conductor_de_oferta();
    actor uuid := auth.uid();
    destino_estado text;
begin
    if c is null or actor is null or p_viaje is null then return false; end if;
    if p_motivo is null or p_motivo not in (
        'Pasajero no se presentó','Problema con el vehículo','Emergencia personal',
        'El pasajero pidió cancelar','Carrera equivocada','Otro motivo'
    ) then raise exception using errcode='22023', message='Selecciona un motivo válido.'; end if;
    perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('viper-oferta:'||c::text,0));
    -- UPDATE takes the same row lock as boarding. A concurrent boarding wins or fails cleanly.
    update public.operaciones o
    set conductor_id=null, vehiculo_id=null, estado='solicitada'
    where o.id=p_viaje and o.conductor_id=c and o.estado='aceptada'
      and not coalesce(o.es_prueba,false)
    returning o.estado into destino_estado;
    if not found then return false; end if;
    if destino_estado is distinct from 'solicitada' then
        raise exception 'No se pudo liberar la asignación.';
    end if;
    delete from public.mv_llegada where viaje=p_viaje and conductor=c;
    insert into movitour_privado.viper_liberaciones_activas(viaje,conductor,actor,motivo)
    values(p_viaje,c,actor,p_motivo);
    return true;
end;
$$;
revoke all on function public.viper_liberar_mi_asignacion_activa(uuid,text) from public, anon;
grant execute on function public.viper_liberar_mi_asignacion_activa(uuid,text) to authenticated;
