create table public.whatsapp_sesiones (
  telefono text primary key,
  version bigint not null default 0,
  datos jsonb not null default '{}',
  actualizado timestamptz not null default now()
);

create table public.whatsapp_eventos (
  id text primary key,
  respuesta text not null,
  enviado boolean not null default false,
  creado timestamptz not null default now()
);

create table public.whatsapp_solicitudes (
  id bigint generated always as identity primary key,
  evento_id text not null unique references public.whatsapp_eventos(id),
  telefono text not null,
  datos jsonb not null,
  creada timestamptz not null default now(),
  atendida boolean not null default false
);

alter table public.whatsapp_sesiones enable row level security;
alter table public.whatsapp_eventos enable row level security;
alter table public.whatsapp_solicitudes enable row level security;
revoke all on public.whatsapp_sesiones, public.whatsapp_eventos, public.whatsapp_solicitudes from public, anon, authenticated;
grant select, insert, update on public.whatsapp_eventos to service_role;
grant select on public.whatsapp_sesiones to service_role;
grant select, update (atendida) on public.whatsapp_solicitudes to authenticated;

create policy "Operaciones consulta solicitudes de WhatsApp"
on public.whatsapp_solicitudes for select to authenticated using (
  exists (select 1 from public.perfiles p where p.id = auth.uid()
    and p.activo and p.rol in ('administrador', 'operaciones'))
);
create policy "Operaciones atiende solicitudes de WhatsApp"
on public.whatsapp_solicitudes for update to authenticated using (
  exists (select 1 from public.perfiles p where p.id = auth.uid()
    and p.activo and p.rol in ('administrador', 'operaciones'))
);

create function public.registrar_evento_whatsapp(
  p_id text, p_telefono text, p_version bigint, p_sesion jsonb,
  p_respuesta text, p_solicitud jsonb
) returns boolean
language plpgsql security definer set search_path = '' as $$
begin
  insert into public.whatsapp_sesiones (telefono) values (p_telefono)
    on conflict do nothing;
  update public.whatsapp_sesiones
    set version = version + 1, datos = p_sesion, actualizado = now()
    where telefono = p_telefono and version = p_version;
  if not found then return false; end if;

  insert into public.whatsapp_eventos (id, respuesta) values (p_id, p_respuesta);
  if p_solicitud is not null then
    insert into public.whatsapp_solicitudes (evento_id, telefono, datos)
      values (p_id, p_telefono, p_solicitud);
  end if;
  return true;
exception when unique_violation then
  return false;
end;
$$;

revoke all on function public.registrar_evento_whatsapp(text, text, bigint, jsonb, text, jsonb) from public, anon, authenticated;
grant execute on function public.registrar_evento_whatsapp(text, text, bigint, jsonb, text, jsonb) to service_role;

create index whatsapp_solicitudes_pendientes on public.whatsapp_solicitudes (creada, id) where not atendida;
