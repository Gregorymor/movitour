-- PROPOSED migration, NOT applied to production.
-- Current operaciones_estado_check only allows solicitada, asignada, en_curso, finalizada, cancelada.
-- Add 'aceptada' explicitly so dispatch can distinguish driver confirmation.
ALTER TABLE public.operaciones DROP CONSTRAINT operaciones_estado_check;
ALTER TABLE public.operaciones ADD CONSTRAINT operaciones_estado_check
CHECK (estado IN ('solicitada','asignada','aceptada','en_curso','finalizada','cancelada'));

-- Restrict execution to authenticated users; authorization is checked against the
-- driver's access mapping and the current assignment in the same transaction.
CREATE OR REPLACE FUNCTION public.aceptar_carrera_conductor(p_operacion_id uuid)
RETURNS boolean LANGUAGE plpgsql SECURITY DEFINER
SET search_path = ''
AS $$
DECLARE v_driver_id uuid;
BEGIN
  IF auth.uid() IS NULL THEN RAISE EXCEPTION 'Sesión requerida'; END IF;

  SELECT ac.conductor_id INTO v_driver_id
  FROM public.accesos_conductores ac
  JOIN public.conductores c ON c.id = ac.conductor_id
  WHERE ac.usuario_id = auth.uid() AND ac.activo IS TRUE
    AND c.activo IS TRUE AND coalesce(c.despacho_suspendido,false) IS FALSE
  LIMIT 1;

  IF v_driver_id IS NULL THEN RAISE EXCEPTION 'Conductor no habilitado'; END IF;

  UPDATE public.operaciones o SET estado = 'aceptada'
  WHERE o.id = p_operacion_id AND o.conductor_id = v_driver_id
    AND o.estado = 'asignada'
    AND EXISTS (SELECT 1 FROM public.empleados e
      WHERE e.id = o.empleado_id AND e.activo IS TRUE);

  IF NOT FOUND THEN RAISE EXCEPTION 'Carrera no disponible para aceptación'; END IF;
  RETURN true;
END $$;

REVOKE ALL ON FUNCTION public.aceptar_carrera_conductor(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.aceptar_carrera_conductor(uuid) TO authenticated;
-- Before deployment: audit existing UPDATE/SELECT RLS policies and dispatch UI state mapping.
