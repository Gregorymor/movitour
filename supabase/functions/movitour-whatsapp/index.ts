import { createClient } from "npm:@supabase/supabase-js@2";
import { responder } from "./conversacion.mjs";

const env = (nombre: string) => Deno.env.get(nombre) ?? "";
const secret = env("WHATSAPP_APP_SECRET");
const verifyToken = env("WHATSAPP_VERIFY_TOKEN");
const accessToken = env("WHATSAPP_ACCESS_TOKEN");
const phoneId = env("WHATSAPP_PHONE_NUMBER_ID");
const graphVersion = env("WHATSAPP_GRAPH_VERSION");
const testerNumbers = new Set(env("WHATSAPP_TEST_NUMBERS").split(",").map((n) => n.trim()));
const sb = createClient(env("SUPABASE_URL"), env("SUPABASE_SERVICE_ROLE_KEY"), {
  auth: { persistSession: false, autoRefreshToken: false },
});
const encoder = new TextEncoder();

type Message = {
  id: string;
  from: string;
  type: string;
  text?: { body: string };
  location?: { latitude: number; longitude: number };
};
type Webhook = {
  object: string;
  entry?: { changes?: { field: string; value: {
    metadata?: { phone_number_id?: string };
    messages?: Message[];
  } }[] }[];
};

async function signatureValid(body: ArrayBuffer, header: string) {
  const hex = /^sha256=([a-f0-9]{64})$/i.exec(header)?.[1];
  if (!secret || !hex) return false;
  const signature = Uint8Array.from(hex.match(/../g)!, (byte) => parseInt(byte, 16));
  const key = await crypto.subtle.importKey("raw", encoder.encode(secret), {
    name: "HMAC", hash: "SHA-256",
  }, false, ["verify"]);
  return crypto.subtle.verify("HMAC", key, signature, body);
}

async function processMessage(message: Message) {
  if (!message.id || !/^\d{8,15}$/.test(message.from) || !testerNumbers.has(message.from)) return;
  for (let attempt = 0; attempt < 5; attempt++) {
    const existing = await sb.from("whatsapp_eventos").select("respuesta,enviado").eq("id", message.id).maybeSingle();
    if (existing.error) throw existing.error;
    if (existing.data?.enviado) return;
    let reply = existing.data?.respuesta;
    if (!reply) {
      const { data, error } = await sb.from("whatsapp_sesiones").select("version,datos,actualizado").eq("telefono", message.from).maybeSingle();
      if (error) throw error;
      const recent = data && Date.now() - Date.parse(data.actualizado) < 30 * 60 * 1000;
      const result = responder(recent ? data.datos : {}, {
        texto: message.type === "text" ? message.text?.body : undefined,
        ubicacion: message.type === "location" ? message.location : undefined,
      });
      const saved = await sb.rpc("registrar_evento_whatsapp", {
        p_id: message.id, p_telefono: message.from, p_version: data?.version ?? 0,
        p_sesion: result.sesion, p_respuesta: result.respuesta, p_solicitud: result.solicitud ?? null,
      });
      if (saved.error) throw saved.error;
      if (!saved.data) continue;
      reply = result.respuesta;
    }
    const sent = await fetch(`https://graph.facebook.com/${graphVersion}/${phoneId}/messages`, {
      method: "POST",
      headers: { Authorization: `Bearer ${accessToken}`, "Content-Type": "application/json" },
      body: JSON.stringify({ messaging_product: "whatsapp", to: message.from, type: "text", text: { body: reply } }),
      signal: AbortSignal.timeout(8000),
    });
    if (!sent.ok) throw new Error("Graph API devolvió " + sent.status);
    const { error: markError } = await sb.from("whatsapp_eventos").update({ enviado: true }).eq("id", message.id);
    if (markError) throw markError;
    return;
  }
  throw new Error("No se pudo registrar el mensaje tras varios intentos");
}

Deno.serve(async (request) => {
  if (request.method === "GET") {
    const query = new URL(request.url).searchParams;
    const challenge = query.get("hub.challenge");
    if (challenge && verifyToken && query.get("hub.mode") === "subscribe" && query.get("hub.verify_token") === verifyToken) {
      return new Response(challenge);
    }
    return new Response(null, { status: 403 });
  }
  if (request.method !== "POST") return new Response(null, { status: 405 });
  const body = await request.arrayBuffer();
  if (!await signatureValid(body, request.headers.get("X-Hub-Signature-256") ?? "")) {
    return new Response(null, { status: 401 });
  }
  if (!accessToken || !/^\d+$/.test(phoneId) || !/^v\d+\.\d+$/.test(graphVersion)) {
    return new Response(null, { status: 503 });
  }
  try {
    const webhook = JSON.parse(new TextDecoder().decode(body)) as Webhook;
    if (webhook.object === "whatsapp_business_account") {
      for (const entry of webhook.entry ?? []) {
        for (const change of entry.changes ?? []) {
          if (change.field !== "messages" || change.value.metadata?.phone_number_id !== phoneId) continue;
          for (const message of change.value.messages ?? []) await processMessage(message);
        }
      }
    }
    return new Response("OK");
  } catch (error) {
    console.error("Error al procesar evento de WhatsApp", error instanceof Error ? error.name : "Supabase");
    return new Response(null, { status: 500 });
  }
});
