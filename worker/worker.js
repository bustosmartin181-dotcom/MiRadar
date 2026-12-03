/**
 * Mi Radar — intermediario en Cloudflare Workers.
 *
 * Qué hace:
 *  - /opensky  → consulta OpenSky con TU cuenta (las claves quedan en Cloudflare, no en la app).
 *  - /rutas    → busca origen y destino de los vuelos en adsb.im (con memoria de 6 horas).
 *  - /estado   → para probar que todo anda (no muestra las claves).
 *
 * Variables secretas que hay que cargar en Cloudflare (Settings → Variables and Secrets):
 *  OPENSKY_ID       → el client_id de tu cuenta OpenSky
 *  OPENSKY_SECRETO  → el client_secret de tu cuenta OpenSky
 */

const VERSION = "1";
const URL_TOKEN = "https://auth.opensky-network.org/auth/realms/opensky-network/protocol/openid-connect/token";
const URL_RUTAS = "http://adsb.im/api/0/routeset";
const AGENTE = "MiRadar-Worker/1 (app personal; +https://github.com/bustosmartin181-dotcom/MiRadar)";

let token = null;
let tokenVence = 0;
let ultimoPedidoRutas = 0;

function json(datos, estado = 200, extra = {}) {
  return new Response(typeof datos === "string" ? datos : JSON.stringify(datos), {
    status: estado,
    headers: { "content-type": "application/json; charset=utf-8", "access-control-allow-origin": "*", ...extra },
  });
}

async function tokenOpenSky(env) {
  if (!env.OPENSKY_ID || !env.OPENSKY_SECRETO) return null;
  if (token && Date.now() < tokenVence) return token;
  const r = await fetch(URL_TOKEN, {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "client_credentials",
      client_id: env.OPENSKY_ID,
      client_secret: env.OPENSKY_SECRETO,
    }),
  });
  if (!r.ok) throw new Error("OpenSky rechazó la cuenta (" + r.status + ")");
  const j = await r.json();
  token = j.access_token;
  tokenVence = Date.now() + ((j.expires_in || 1800) - 60) * 1000;
  return token;
}

/** Redondea la caja a medio grado para que varios celulares compartan la misma consulta. */
export function cajaRedondeada(q) {
  const r = (v, f) => Math.max(-180, Math.min(180, f(Number(v) * 2) / 2));
  const c = {
    lamin: r(q.get("lamin"), Math.floor), lomin: r(q.get("lomin"), Math.floor),
    lamax: r(q.get("lamax"), Math.ceil), lomax: r(q.get("lomax"), Math.ceil),
  };
  if (Object.values(c).some(Number.isNaN)) return null;
  // tope de 10×10 grados (2 créditos por consulta)
  if (c.lamax - c.lamin > 10) { const m = (c.lamax + c.lamin) / 2; c.lamin = m - 5; c.lamax = m + 5; }
  if (c.lomax - c.lomin > 10) { const m = (c.lomax + c.lomin) / 2; c.lomin = m - 5; c.lomax = m + 5; }
  return c;
}

async function openSky(req, env, ctx) {
  const c = cajaRedondeada(new URL(req.url).searchParams);
  if (!c) return json({ error: "faltan lamin, lomin, lamax, lomax" }, 400);
  const destino = `https://opensky-network.org/api/states/all?lamin=${c.lamin}&lomin=${c.lomin}&lamax=${c.lamax}&lomax=${c.lomax}`;
  const clave = new Request("https://memoria.miradar/opensky?" + new URLSearchParams(c));
  const guardado = await caches.default.match(clave);
  if (guardado) return guardado;

  const tk = await tokenOpenSky(env);
  const r = await fetch(destino, { headers: tk ? { authorization: "Bearer " + tk } : {} });
  if (r.status === 401) { token = null; tokenVence = 0; }
  const cuerpo = await r.text();
  const resp = json(cuerpo, r.status, {
    "cache-control": "public, max-age=15",
    "x-rate-limit-remaining": r.headers.get("x-rate-limit-remaining") || "",
    "x-miradar-cuenta": tk ? "si" : "no",
  });
  if (r.ok) ctx.waitUntil(caches.default.put(clave, resp.clone()));
  return resp;
}

/** Junta lo que ya sabemos de memoria con lo que hay que preguntarle a adsb.im. */
async function rutas(req, ctx) {
  let pedido;
  try { pedido = await req.json(); } catch { return json({ error: "cuerpo inválido" }, 400); }
  const aviones = (pedido.planes || []).filter((p) => p && p.callsign).slice(0, 100);
  const resultado = [];
  const faltan = [];
  for (const p of aviones) {
    const cs = String(p.callsign).trim().toUpperCase();
    const m = await caches.default.match(new Request("https://memoria.miradar/ruta/" + cs));
    if (m) { const r = await m.json(); if (r && r.callsign) resultado.push(r); }
    else faltan.push({ callsign: cs, lat: Number(p.lat), lng: Number(p.lng) });
  }
  // adsb.im pide no preguntar más de una vez cada 30 s
  if (faltan.length && Date.now() - ultimoPedidoRutas > 30_000) {
    ultimoPedidoRutas = Date.now();
    const r = await fetch(URL_RUTAS, {
      method: "POST",
      headers: { "content-type": "application/json", "user-agent": AGENTE },
      body: JSON.stringify({ planes: faltan }),
    });
    if (r.ok) {
      const lista = await r.json();
      const encontradas = new Set();
      for (const ruta of lista) {
        const cs = String(ruta.callsign || "").toUpperCase();
        if (!cs) continue;
        encontradas.add(cs);
        resultado.push(ruta);
        ctx.waitUntil(caches.default.put(new Request("https://memoria.miradar/ruta/" + cs),
          json(ruta, 200, { "cache-control": "public, max-age=21600" })));
      }
      // los que no tienen ruta: no volver a preguntar por 30 minutos
      for (const f of faltan) if (!encontradas.has(f.callsign)) {
        ctx.waitUntil(caches.default.put(new Request("https://memoria.miradar/ruta/" + f.callsign),
          json({}, 200, { "cache-control": "public, max-age=1800" })));
      }
    }
  }
  return json(resultado);
}

async function estado(env) {
  const info = { app: "Mi Radar", version: VERSION, cuentaOpenSky: !!(env.OPENSKY_ID && env.OPENSKY_SECRETO) };
  try {
    const tk = await tokenOpenSky(env);
    info.tokenOpenSky = tk ? "ok" : "sin cuenta";
    const r = await fetch("https://opensky-network.org/api/states/all?lamin=-33.5&lomin=-69.5&lamax=-32.5&lomax=-68.5",
      { headers: tk ? { authorization: "Bearer " + tk } : {} });
    info.openSky = r.status;
    info.creditosRestantes = r.headers.get("x-rate-limit-remaining");
  } catch (e) { info.openSkyError = String(e.message || e); }
  try {
    const r = await fetch(URL_RUTAS, {
      method: "POST", headers: { "content-type": "application/json", "user-agent": AGENTE },
      body: JSON.stringify({ planes: [{ callsign: "ARG1405", lat: -32.8, lng: -68.8 }] }),
    });
    info.rutas = r.status;
  } catch (e) { info.rutasError = String(e.message || e); }
  return json(info);
}

export default {
  async fetch(req, env, ctx) {
    const ruta = new URL(req.url).pathname;
    try {
      if (ruta === "/opensky") return await openSky(req, env, ctx);
      if (ruta === "/rutas" && req.method === "POST") return await rutas(req, ctx);
      if (ruta === "/estado") return await estado(env);
      return json({ app: "Mi Radar", version: VERSION, ok: true });
    } catch (e) {
      return json({ error: String(e.message || e) }, 502);
    }
  },
};
