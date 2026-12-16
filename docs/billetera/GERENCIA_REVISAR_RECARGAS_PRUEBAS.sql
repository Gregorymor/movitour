-- Panel de revisión SOLO para administración y SOLO en Movitour Pruebas.
-- No existe función para aprobar depósitos o acreditar saldos.
create or replace function public.listar_recargas_billetera_gerencia(p_limite integer default 50)
returns jsonb language plpgsql stable security definer set search_path=''
as $$
declare v_uid uuid:=auth.uid();v_data jsonb:='[]'::jsonb;
begin
 if v_uid is null or not exists(select 1 from public.perfiles where id=v_uid and activo is true and rol='administrador')
 then raise exception 'Acceso administrativo requerido' using errcode='42501'; end if;
 if p_limite is null or p_limite<1 or p_limite>100 then raise exception 'Límite inválido' using errcode='22023'; end if;
 select coalesce(jsonb_agg(jsonb_build_object(
  'id',x.id,'conductor',x.conductor,'importe_centavos',x.importe_centavos,
  'estado',x.estado,'solicitada_en',x.solicitada_en) order by x.solicitada_en desc,x.id desc),'[]'::jsonb)
 into v_data
 from (
    select r.id,c.nombre as conductor,r.importe_centavos,r.estado,r.solicitada_en
    from billetera.solicitudes_recarga r
    join billetera.cuentas w on w.id=r.cuenta_id
    join public.conductores c on c.id=w.conductor_id
    order by r.solicitada_en desc,r.id desc limit p_limite
 ) x;
 return v_data;
end $$;
revoke all on function public.listar_recargas_billetera_gerencia(integer) from public,anon,authenticated;
grant execute on function public.listar_recargas_billetera_gerencia(integer) to authenticated;

create or replace function public.rechazar_recarga_billetera_gerencia(p_solicitud uuid)
returns jsonb language plpgsql volatile security definer set search_path=''
as $$
declare v_uid uuid:=auth.uid();v_s billetera.solicitudes_recarga%rowtype;
begin
 if v_uid is null or not exists(select 1 from public.perfiles where id=v_uid and activo is true and rol='administrador')
 then raise exception 'Acceso administrativo requerido' using errcode='42501'; end if;
 if p_solicitud is null then raise exception 'Solicitud requerida' using errcode='22023'; end if;
 select * into v_s from billetera.solicitudes_recarga where id=p_solicitud for update;
 if not found then raise exception 'Solicitud no encontrada' using errcode='P0002'; end if;
 if v_s.estado='confirmada' then raise exception 'No puede revertirse una solicitud ya confirmada'; end if;
 if v_s.estado='pendiente' then
   update billetera.solicitudes_recarga set estado='rechazada' where id=p_solicitud;
   insert into billetera.auditoria(accion,actor_id,objeto_id,datos)
    values('rechazo_recarga_pruebas',v_uid,p_solicitud,jsonb_build_object('importe_centavos',v_s.importe_centavos));
 end if;
 return jsonb_build_object('id',p_solicitud,'estado','rechazada','modo','pruebas');
end $$;
revoke all on function public.rechazar_recarga_billetera_gerencia(uuid) from public,anon,authenticated;
grant execute on function public.rechazar_recarga_billetera_gerencia(uuid) to authenticated;