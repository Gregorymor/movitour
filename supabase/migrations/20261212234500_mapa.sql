create or replace function public.movitour_mis_vehiculos_mapa()
returns table(placa text,color text)
language sql stable security definer set search_path='' as $$
 select v.placa::text,v.color::text from public.vehiculos v
 join public.conductores c on c.id=v.conductor_id
 join public.accesos_conductores a on a.conductor_id=c.id
 where a.usuario_id=auth.uid() and a.activo and c.activo order by v.placa
$$;
revoke all on function public.movitour_mis_vehiculos_mapa() from public,anon;
grant execute on function public.movitour_mis_vehiculos_mapa() to authenticated;
notify pgrst,'reload schema';
