-- Chat acotado a una carrera. Ejecutar en Pruebas antes de desplegar.
create table if not exists movitour_privado.mv_chat_mensajes (
 id uuid primary key default gen_random_uuid(),
 carrera uuid not null references public.operaciones(id) on delete cascade,
 canal text not null,
 autor uuid not null,
 autor_rol text not null check (autor_rol in ('conductor','pasajero','central')),
 nonce uuid not null,
 mensaje text not null check (char_length(btrim(mensaje)) between 1 and 1000),
 creado timestamptz not null default now(),
 unique (autor,nonce)
);
alter table movitour_privado.mv_chat_mensajes enable row level security;
revoke all on table movitour_privado.mv_chat_mensajes from public,anon,authenticated;
create index if not exists mv_chat_mensajes_sala_idx on movitour_privado.mv_chat_mensajes(carrera,canal,creado desc,id desc);
create index if not exists mv_chat_mensajes_autor_fecha_idx on movitour_privado.mv_chat_mensajes(autor,creado desc);
create or replace function movitour_privado.mv_chat_salas(p_modo text, p_operacion uuid default null)
returns table(carrera uuid,sala text,titulo text,fecha timestamptz,abierta boolean)
language sql stable security definer set search_path=''
as $$
 with candidatas as (
   select o.*, case when e.activo is true and emp.activa is true and emp.codigo='VIP' then
            exists(select 1 from movitour_privado.accesos_clientes_particulares ac
                   where ac.pasajero_id=e.id and ac.activo) else false end as cliente_verificado,
          coalesce(c.activo,false) and not coalesce(c.despacho_suspendido,false) as conductor_activo
     from public.operaciones o
     left join public.empleados e on e.id=o.empleado_id and e.empresa_id=o.empresa_id
     left join public.empresas emp on emp.id=o.empresa_id
     left join public.conductores c on c.id=o.conductor_id
    where auth.uid() is not null and (p_operacion is null or o.id=p_operacion)
      and o.estado in ('solicitada','asignada','aceptada','en_curso','finalizada')
      and o.es_prueba is not true
      and (o.estado<>'finalizada' or o.fecha_servicio>=now()-interval '7 days')
      and case p_modo
        when 'central' then exists (select 1 from public.perfiles p where p.id=auth.uid() and p.activo
                                        and p.rol::text in ('administrador','operaciones'))
                       and movitour_privado.personal_permite(array['despacho'])
        when 'conductor' then movitour_privado.es_conductor_activo_asignado(o.conductor_id)
        when 'pasajero' then e.activo is true and emp.activa is true and emp.codigo='VIP'
                           and exists(select 1 from movitour_privado.accesos_clientes_particulares ac
                                      where ac.pasajero_id=e.id and ac.usuario_id=auth.uid() and ac.activo)
        else false end
 )
 select o.id, k.clave, coalesce(o.numero_servicio,'Carrera') || ' · ' || k.etiqueta,
        o.fecha_servicio, o.estado<>'finalizada'
 from candidatas o
 cross join lateral (values
   ('d:'||o.id::text||':'||o.conductor_id::text, case when p_modo='central' then 'Chat con conductor' else 'Chat con Central' end,
      o.conductor_activo and p_modo in ('conductor','central')),
   ('c:'||o.id::text||':'||o.empresa_id::text||':'||o.empleado_id::text,case when p_modo='central' then 'Chat con cliente' else 'Chat con Central' end,
      o.cliente_verificado and p_modo in ('pasajero','central')),
   ('s:'||o.id::text||':'||o.empresa_id::text||':'||o.empleado_id::text||':'||o.conductor_id::text,'Chat de la carrera',
      o.conductor_activo and o.cliente_verificado)
 ) k(clave,etiqueta,elegible)
 where k.elegible
 order by o.fecha_servicio desc,o.id desc,k.clave
 limit 60;
$$;
revoke all on function movitour_privado.mv_chat_salas(text,uuid) from public,anon,authenticated;
create or replace function public.mv_chat(modo text, sala text default null, texto text default null, envio uuid default null)
returns jsonb language plpgsql security definer set search_path=''
as $$
declare
 u uuid:=auth.uid();
 viaje uuid;
 room record;
 msg text;
 existente record;
begin
 if u is null or modo is null or modo not in ('central','conductor','pasajero') then raise exception 'Acceso no disponible' using errcode='42501'; end if;
 if sala is null then
   if texto is not null or envio is not null then raise exception 'Selecciona una conversación'; end if;
   return coalesce((select jsonb_agg(jsonb_build_object('sala',r.sala,'titulo',r.titulo,'abierta',r.abierta) order by r.fecha desc,r.sala)
    from movitour_privado.mv_chat_salas(modo) r),'[]'::jsonb);
 end if;
 if length(sala)>160 or sala !~ '^[dcs]:[0-9a-f-]{36}(:[0-9a-f-]{36}){1,3}$'
     or split_part(sala,':',2) !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
 then raise exception 'Conversación no disponible' using errcode='42501'; end if;
 viaje:=split_part(sala,':',2)::uuid;
 select * into room from movitour_privado.mv_chat_salas(modo,viaje) r where r.sala=mv_chat.sala;
 if not found then raise exception 'Conversación no disponible' using errcode='42501'; end if;
 if texto is not null then
   perform 1 from public.operaciones o where o.id=viaje for share;
   select * into room from movitour_privado.mv_chat_salas(modo,viaje) r where r.sala=mv_chat.sala;
   if not found then raise exception 'Conversación no disponible' using errcode='42501'; end if;
   msg:=btrim(texto);
   if envio is null or char_length(msg) not between 1 and 1000 or msg ~ '^[[:space:]]*$'
    then raise exception 'Revisa el mensaje'; end if;
   perform pg_advisory_xact_lock(hashtextextended(u::text,84717));
   select m.carrera,m.canal,m.mensaje,m.autor_rol into existente from movitour_privado.mv_chat_mensajes m where m.autor=u and m.nonce=envio;
   if found then
     if (existente.carrera,existente.canal,existente.mensaje,existente.autor_rol) is distinct from (viaje,sala,msg,modo) then raise exception 'Identificador de envío ya utilizado'; end if;
   else
     if not room.abierta then raise exception 'La carrera está terminada. El chat es de solo lectura.'; end if;
     if (select count(*) from movitour_privado.mv_chat_mensajes m where m.autor=u and m.creado>now()-interval '1 minute')>=20
      then raise exception 'Espera un momento antes de enviar más mensajes.'; end if;
     insert into movitour_privado.mv_chat_mensajes(carrera,canal,autor,autor_rol,nonce,mensaje) values(viaje,sala,u,modo,envio,msg);
   end if;
 elsif envio is not null then raise exception 'Revisa el mensaje'; end if;
 return coalesce((
   select jsonb_agg(jsonb_build_object('id',m.id,'autor',case m.autor_rol when 'central' then 'Central' when 'conductor' then 'Conductor' else 'Cliente' end,
      'hora',to_char(m.creado at time zone 'America/Guayaquil','HH24:MI'),'mensaje',m.mensaje,'propio',m.autor=u) order by m.creado desc,m.id desc)
   from (select * from movitour_privado.mv_chat_mensajes v where v.carrera=viaje and v.canal=sala order by v.creado desc,v.id desc limit 100) m
 ),'[]'::jsonb);
end;
$$;
revoke all on function public.mv_chat(text,text,text,uuid) from public,anon,authenticated;
grant execute on function public.mv_chat(text,text,text,uuid) to authenticated;
