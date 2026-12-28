import { createClient } from "npm:@supabase/supabase-js@2.49.4";

const recent = new Map<string,number>();
function coordinates(value: string) {
  let text = value?.trim() || "";
  if (text.startsWith("https://")) {
    try {
      const url = new URL(text);
      if (!["google.com","www.google.com","maps.google.com"].includes(url.hostname)) return;
      text = url.searchParams.get("query") || url.searchParams.get("q") || "";
    } catch { return; }
  }
  const pair = text.replace(/^geo:/,"").split("?")[0].match(/^([+-]?\d+(?:\.\d+)?),\s*([+-]?\d+(?:\.\d+)?)$/);
  if (!pair) return;
  const latitude = Number(pair[1]), longitude = Number(pair[2]);
  if (Math.abs(latitude)<=90 && Math.abs(longitude)<=180 && (latitude || longitude)) return {latitude,longitude};
}

Deno.serve(async req => {
  const send = (data: unknown,status=200) => Response.json(data,{status,headers:{"Cache-Control":"no-store"}});
  const fail = (status:number) => send({error:"Ruta no disponible"},status);
  if (req.method !== "POST") return fail(405);
  const auth = req.headers.get("authorization");
  if (!auth?.startsWith("Bearer ")) return fail(401);
  try {
    const client = createClient(Deno.env.get("SUPABASE_URL")!,Deno.env.get("SUPABASE_ANON_KEY")!,
      {global:{headers:{Authorization:auth}},auth:{persistSession:false}});
    const {data:{user},error} = await client.auth.getUser();
    if (error || !user) return fail(401);
    const {id,stop,latitude,longitude} = await req.json();
    if (typeof id!=="string" || !/^[\da-f-]{36}$/i.test(id) || !["pickup","dropoff"].includes(stop)
        || !Number.isFinite(latitude) || !Number.isFinite(longitude)
        || Math.abs(latitude)>90 || Math.abs(longitude)>180) return fail(400);
    const {data:driver} = await client.rpc("movitour_conductor",{accion:"resumen",datos:{modo:"portal"}});
    if (!driver?.id) return fail(403);
    const {data:ride} = await client.from("operaciones").select("origen,destino,gps_origen,gps_destino")
      .eq("id",id).eq("conductor_id",driver.id).in("estado",["aceptada","en_curso"]).maybeSingle();
    if (!ride) return fail(403);
    const address = (stop==="pickup"?ride.origen:ride.destino)?.trim() || "";
    const point = coordinates(stop==="pickup"?ride.gps_origen:ride.gps_destino) || coordinates(address);
    if (!point && (!address || address.length>250 || /^https?:/i.test(address))) return fail(422);
    const key = Deno.env.get("GOOGLE_ROUTES_API_KEY");
    if (!key) return fail(503);
    const now=Date.now();
    for (const [id,expiry] of recent) if (expiry<=now) recent.delete(id);
    if (recent.has(user.id)) return fail(429);
    recent.set(user.id,now+5000);
    const response = await fetch("https://routes.googleapis.com/directions/v2:computeRoutes",{
      method:"POST",signal:AbortSignal.timeout(12000),
      headers:{"Content-Type":"application/json","X-Goog-Api-Key":key,
        "X-Goog-FieldMask":"routes.distanceMeters,routes.duration,routes.polyline.geoJsonLinestring,routes.legs.steps.endLocation.latLng,routes.legs.steps.navigationInstruction.instructions,geocodingResults.destination"},
      body:JSON.stringify({origin:{location:{latLng:{latitude,longitude}}},
        destination:point?{location:{latLng:point}}:{address:address+", Ecuador"},
        travelMode:"DRIVE",polylineEncoding:"GEO_JSON_LINESTRING",languageCode:"es",regionCode:"EC",units:"METRIC"})
    });
    if (!response.ok) return fail(502);
    const result=await response.json(), route=result.routes?.[0], geo=result.geocodingResults?.destination;
    if (!point && (!geo?.placeId || geo.partialMatch)) return fail(422);
    if (!route?.polyline?.geoJsonLinestring?.coordinates?.length) return fail(404);
    return send({route,byAddress:!point});
  } catch {return fail(502);}
});
