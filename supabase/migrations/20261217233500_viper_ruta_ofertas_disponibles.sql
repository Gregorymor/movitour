-- Keep existing eligibility and response contract intact for old APKs.
-- Return only route labels, references and GPS flags, not raw GPS links or customer data.
create or replace function public.viper_ofertas_disponibles_v2()
returns table (
  id uuid, numero text, lanzada_en timestamptz, valor_conductor numeric, segundos_aviso integer,
  origen text, destino text, referencia_origen text, referencia_destino text,
  origen_con_gps boolean, destino_con_gps boolean
)
language sql security definer set search_path to ''
as $$
  select f.id, f.numero, f.lanzada_en, f.valor_conductor, f.segundos_aviso,
         nullif(btrim(o.origen), ''), nullif(btrim(o.destino), ''),
         nullif(btrim(o.referencia_origen), ''), nullif(btrim(o.referencia_destino), ''),
         nullif(btrim(o.gps_origen), '') is not null, nullif(btrim(o.gps_destino), '') is not null
  from public.viper_ofertas_disponibles() f
  join public.operaciones o on o.id = f.id
  where auth.uid() is not null
    and o.estado = 'solicitada' and o.conductor_id is null and o.vehiculo_id is null
  order by f.lanzada_en desc
$$;

revoke all on function public.viper_ofertas_disponibles_v2() from public, anon;
grant execute on function public.viper_ofertas_disponibles_v2() to authenticated;
