package com.miradar.app

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject

/** Datos de los aviones que necesita la página 3D. */
fun avionesPara3D(lista: List<Avion>): String {
    val a = JSONArray()
    for (x in lista) {
        a.put(JSONObject().apply {
            put("hex", x.hex)
            put("titulo", x.titulo)
            put("modelo", listOfNotNull(Modelos.buscar(x.tipo)?.nombre ?: x.descripcion ?: x.tipo, x.matricula).joinToString(" · "))
            // la altura GPS es la real; la barométrica puede variar unos cientos de metros con el clima
            (x.altitudGpsMetros ?: x.altitudMetros)?.let { put("alt", it) }
            put("tierra", x.enTierra)
            put("lat", x.lat); put("lon", x.lon)
            x.rumbo?.let { put("rumbo", it) }
            x.velocidadKmh?.let { put("vel", it) }
            put("color", String.format("#%06X", colorEnMapa(x.squawk, x.militar, false, AMARILLO_RADAR, ROJO_ELEGIDO) and 0xFFFFFF))
            x.emergencia?.let { put("emergencia", it); put("squawk", x.squawk) }
        })
    }
    return a.toString()
}

/**
 * Vista 3D: mapa inclinado con el relieve real (la Cordillera en 3D) y cada avión
 * a su altura sobre el suelo. Usa MapLibre (gratis, viene adentro de la app).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Vista3D(
    aviones: List<Avion>, lat: Double, lon: Double, zoom: Double, elegido: String?,
    alMover: (Double, Double, Double) -> Unit = { _, _, _ -> }, cerrar: () -> Unit,
) {
    val contexto = LocalContext.current
    var listo by remember { mutableStateOf(false) }
    val principal = remember { Handler(Looper.getMainLooper()) }
    val cerrarActual by rememberUpdatedState(cerrar)
    val moverActual by rememberUpdatedState(alMover)
    val web = remember {
        val cargador = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(contexto))
            .build()
        WebView(contexto).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            setBackgroundColor(0xFF0B1520.toInt())
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    cargador.shouldInterceptRequest(request.url)
            }
            addJavascriptInterface(object {
                @JavascriptInterface fun cerrar() { principal.post { cerrarActual() } }
                @JavascriptInterface fun listo() { principal.post { listo = true } }
                @JavascriptInterface fun movido(la: Double, lo: Double, z: Double) { principal.post { moverActual(la, lo, z) } }
            }, "MiRadar")
            loadUrl("https://appassets.androidplatform.net/assets/3d/vista3d.html")
        }
    }
    // Al abrir: centra donde estabas mirando (o en el avión elegido)
    LaunchedEffect(listo) {
        if (listo) {
            val sel = aviones.firstOrNull { it.hex == elegido }
            val la = sel?.lat ?: lat
            val lo = sel?.lon ?: lon
            // MapLibre usa mosaicos de 512: su zoom es 1 menos que el del mapa común
            web.evaluateJavascript("centrar($la,$lo,${(zoom - 1).coerceIn(5.0, 14.0)},${elegido?.let { JSONObject.quote(it) } ?: "null"})", null)
        }
    }
    // Cada 2 segundos llegan las posiciones nuevas
    LaunchedEffect(aviones, listo) {
        if (listo) web.evaluateJavascript("actualizar(${avionesPara3D(aviones)})", null)
    }
    DisposableEffect(Unit) { onDispose { web.destroy() } }
    AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
}
