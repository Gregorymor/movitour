CREATE OR REPLACE FUNCTION public.aceptar_carrera_conductor(p_operacion_id uuid)
 RETURNS boolean
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
DECLARE v_conductor uuid;
BEGIN
 IF auth.uid() IS NULL THEN RAISE EXCEPTION 'Sesión requerida'; END IF;
 SELECT ac.conductor_id INTO v_conductor FROM public.accesos_conductores ac
 JOIN public.conductores c ON c.id=ac.conductor_id
 WHERE ac.usuario_id=auth.uid() AND ac.activo IS TRUE AND c.activo IS TRUE
 AND coalesce(c.despacho_suspendido,false) IS FALSE LIMIT 1;
 IF v_conductor IS NULL THEN RAISE EXCEPTION 'Conductor no habilitado'; END IF;
 -- The same transaction lock as viper_tomar_oferta; serializes all acceptance paths.
 PERFORM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('viper-oferta:'||v_conductor::text,0));
 IF EXISTS (SELECT 1 FROM public.operaciones o WHERE o.conductor_id=v_conductor AND o.estado IN ('aceptada','en_curso') AND o.id<>p_operacion_id) THEN
    RAISE EXCEPTION 'Termina tu carrera activa antes de aceptar otra. La asignación queda en cola.';
 END IF;
 IF EXISTS (SELECT 1 FROM public.operaciones o WHERE o.id=p_operacion_id AND o.conductor_id=v_conductor AND o.estado='aceptada') THEN RETURN true; END IF;
 UPDATE public.operaciones o SET estado='aceptada'
 WHERE o.id=p_operacion_id AND o.conductor_id=v_conductor AND o.estado='asignada'
 AND EXISTS (SELECT 1 FROM public.empleados e WHERE e.id=o.empleado_id AND e.activo IS TRUE);
 IF NOT FOUND THEN RAISE EXCEPTION 'Carrera no disponible'; END IF;
 RETURN true;
END $function$;

CREATE OR REPLACE FUNCTION public.viper_ofertas_disponibles()
 RETURNS TABLE(id uuid, numero text, lanzada_en timestamp with time zone, valor_conductor numeric, segundos_aviso integer)
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare c uuid:=movitour_privado.viper_conductor_de_oferta();
begin
 if c is null or not exists(select 1 from movitour_privado.viper_presencia_oferta p where p.conductor=c and p.vence_en>now())
    or movitour_privado.viper_vehiculo_para_oferta(c) is null
 then return; end if;
 return query select o.id,o.numero_servicio,f.lanzada_en,o.valor_conductor,
   case when exists(select 1 from public.operaciones a where a.conductor_id=c and a.estado in ('aceptada','en_curso')) then 0
   else greatest(0,least(60,ceil(extract(epoch from (f.lanzada_en+interval '60 seconds'-now())))::int)) end
 from movitour_privado.viper_oferta_despacho f join public.operaciones o on o.id=f.operacion
 join public.empleados e on e.id=o.empleado_id and e.activo
 where o.estado='solicitada' and o.conductor_id is null and o.vehiculo_id is null
   and (f.lanzada_en at time zone 'America/Guayaquil')::date=(now() at time zone 'America/Guayaquil')::date
 order by f.lanzada_en desc limit 50;
end;
$function$;
