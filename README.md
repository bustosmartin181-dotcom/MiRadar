# Mi Radar

App Android (Kotlin + Jetpack Compose) para ver los aviones en vivo sobre Mendoza, tipo Flightradar24, con todos los datos a la vista.

- Mapa: OpenStreetMap (osmdroid), gratis y sin clave.
- Datos: adsb.lol (gratis, ~500 consultas por día). La app actualiza cada 30 segundos y se pausa cuando está minimizada.
- Ficha del avión: altura, altitud GPS, velocidad, velocidad verdadera e indicada, Mach, sube/baja, rumbo, viento, temperatura, squawk, país y código OACI.

## Cómo se arma el APK
Cada vez que se sube un cambio a `main`, GitHub Actions corre los tests, arma el APK firmado y lo deja en la pestaña **Actions → (la última ejecución) → Artifacts → MiRadar-APK**.

La firma fija está en `firma/miradar.keystore.b64`, así cada versión nueva se instala encima de la anterior sin desinstalar.
