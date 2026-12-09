# Mi Radar

App Android (Kotlin + Jetpack Compose) para ver los aviones en vivo sobre Mendoza, tipo Flightradar24, con todos los datos a la vista.

- Mapa: OpenStreetMap (osmdroid), gratis y sin clave.
- Datos: adsb.lol (gratis, ~500 consultas por día). La app actualiza cada 30 segundos y se pausa cuando está minimizada.
- Ficha del avión: altura, altitud GPS, velocidad, velocidad verdadera e indicada, Mach, sube/baja, rumbo, viento, temperatura, squawk, país y código OACI.

- Satélites en vivo: Estación Espacial (ISS), Tiangong y otras naves, con datos de CelesTrak (gratis, sin clave) y órbitas calculadas en el celu (SGP4). La ficha muestra los próximos pasos sobre vos y puede avisar 5 minutos antes de los que se ven a simple vista.
- Emergencias: aviones con squawk 7700, 7600 o 7500 en rojo, aviso del vigía y lista mundial. Militares en verde y lista mundial.
- Vista 3D: mapa inclinado con el relieve real y los aviones a su altura sobre el suelo (MapLibre GL JS, licencia BSD, va adentro de la app; relieve AWS Terrain Tiles).

Ideas tomadas del proyecto abierto God's Eye View (bilawalsidhu/gods-eye-view, licencia MIT); el código de Mi Radar es propio.

## Cómo se arma el APK
Cada vez que se sube un cambio a `main`, GitHub Actions corre los tests, arma el APK firmado y lo deja en la pestaña **Actions → (la última ejecución) → Artifacts → MiRadar-APK**.

La firma fija está en `firma/miradar.keystore.b64`, así cada versión nueva se instala encima de la anterior sin desinstalar.
