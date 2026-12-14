\set ON_ERROR_STOP on
create role anon;
create role authenticated;
create schema auth;
grant usage on schema auth to authenticated;
create function auth.uid() returns uuid language sql stable as $$ select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid $$;
create schema movitour_privado;
create table public.perfiles(id uuid primary key, rol text, activo boolean);
create table public.empresas(id uuid primary key, codigo text, activa boolean);
create table public.empleados(id uuid primary key, empresa_id uuid, activo boolean);
create table public.conductores(id uuid primary key, activo boolean, despacho_suspendido boolean);
create table public.accesos_conductores(usuario_id uuid,conductor_id uuid,activo boolean);
create table movitour_privado.accesos_clientes_particulares(usuario_id uuid,pasajero_id uuid,activo boolean);
create table public.operaciones(id uuid primary key, conductor_id uuid, empresa_id uuid, empleado_id uuid, numero_servicio text, fecha_servicio timestamptz, estado text, es_prueba boolean);
CREATE OR REPLACE FUNCTION movitour_privado.es_conductor_activo_asignado(p_conductor_id uuid)
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$ select auth.uid() is not null and exists (select 1 from public.accesos_conductores ac join public.conductores c on c.id=ac.conductor_id where ac.usuario_id=auth.uid() and ac.activo is true and c.activo is true and coalesce(c.despacho_suspendido,false) is false and ac.conductor_id=p_conductor_id) $function$;
create table movitour_privado.personal_modulos(usuario_id uuid, modulos text[]);
CREATE OR REPLACE FUNCTION movitour_privado.personal_permite(p_modulos text[])
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
 select coalesce((select p.activo is true and (p.rol='administrador' or pm.modulos && p_modulos)
  from movitour_privado.personal_modulos pm join public.perfiles p on p.id=pm.usuario_id
  where pm.usuario_id=auth.uid()),true)
$function$;
insert into public.perfiles values ('11111111-1111-1111-1111-111111111111','operaciones',true),('55555555-5555-5555-5555-555555555555','operaciones',true);
insert into movitour_privado.personal_modulos values ('55555555-5555-5555-5555-555555555555',array['reportes']);
insert into public.empresas values ('aaaaaaaa-0000-0000-0000-000000000001','VIP',true);
insert into public.empleados values ('bbbbbbbb-0000-0000-0000-000000000001','aaaaaaaa-0000-0000-0000-000000000001',true);
insert into movitour_privado.accesos_clientes_particulares values ('33333333-3333-3333-3333-333333333333','bbbbbbbb-0000-0000-0000-000000000001',true);
insert into public.conductores values ('cccccccc-0000-0000-0000-000000000001',true,false),('cccccccc-0000-0000-0000-000000000002',true,false);
insert into public.accesos_conductores values ('22222222-2222-2222-2222-222222222222','cccccccc-0000-0000-0000-000000000001',true),('44444444-4444-4444-4444-444444444444','cccccccc-0000-0000-0000-000000000002',true);
insert into public.operaciones values ('dddddddd-0000-0000-0000-000000000001','cccccccc-0000-0000-0000-000000000001','aaaaaaaa-0000-0000-0000-000000000001','bbbbbbbb-0000-0000-0000-000000000001','TEST-01',now(),'aceptada',false);
