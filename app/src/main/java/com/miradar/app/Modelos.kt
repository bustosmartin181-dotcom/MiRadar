package com.miradar.app

/**
 * Datos de fanático por modelo (código ICAO de tipo).
 * Los pasajeros son la capacidad típica: cada aerolínea configura sus asientos distinto.
 */
data class Modelo(
    val nombre: String,
    val pasajeros: String,
    val motores: String,
    val alcanceKm: Int,
    val cruceroKmh: Int,
    val dato: String? = null,
)

object Modelos {
    private val tabla = mapOf(
        "A319" to Modelo("Airbus A319", "124 a 156", "2 turbofán", 6_900, 830),
        "A320" to Modelo("Airbus A320", "150 a 186", "2 turbofán", 6_100, 830),
        "A20N" to Modelo("Airbus A320neo", "165 a 186", "2 turbofán", 6_300, 830, "Versión nueva: gasta ~15% menos combustible"),
        "A321" to Modelo("Airbus A321", "185 a 230", "2 turbofán", 5_900, 830, "El más largo de la familia A320"),
        "A21N" to Modelo("Airbus A321neo", "180 a 244", "2 turbofán", 7_400, 830),
        "A332" to Modelo("Airbus A330-200", "247 a 290", "2 turbofán", 13_400, 870),
        "A333" to Modelo("Airbus A330-300", "277 a 300", "2 turbofán", 11_700, 870),
        "A339" to Modelo("Airbus A330-900neo", "260 a 300", "2 turbofán", 13_300, 870),
        "A359" to Modelo("Airbus A350-900", "300 a 350", "2 turbofán", 15_000, 900, "Fuselaje de fibra de carbono"),
        "A35K" to Modelo("Airbus A350-1000", "350 a 410", "2 turbofán", 16_100, 900),
        "A388" to Modelo("Airbus A380", "500 a 575", "4 turbofán", 15_000, 900, "El avión de pasajeros más grande del mundo"),
        "B737" to Modelo("Boeing 737-700", "126 a 149", "2 turbofán", 6_000, 830),
        "B738" to Modelo("Boeing 737-800", "162 a 189", "2 turbofán", 5_400, 840, "Uno de los aviones más vendidos de la historia"),
        "B739" to Modelo("Boeing 737-900", "177 a 215", "2 turbofán", 5_000, 840),
        "B38M" to Modelo("Boeing 737 MAX 8", "162 a 189", "2 turbofán", 6_500, 840),
        "B39M" to Modelo("Boeing 737 MAX 9", "178 a 220", "2 turbofán", 6_100, 840),
        "B752" to Modelo("Boeing 757-200", "200 a 239", "2 turbofán", 7_200, 850),
        "B763" to Modelo("Boeing 767-300", "218 a 269", "2 turbofán", 11_000, 850),
        "B772" to Modelo("Boeing 777-200", "300 a 400", "2 turbofán", 13_000, 905),
        "B77W" to Modelo("Boeing 777-300ER", "350 a 400", "2 turbofán", 13_600, 905, "Sus motores GE90 están entre los más potentes del mundo"),
        "B788" to Modelo("Boeing 787-8 Dreamliner", "240 a 250", "2 turbofán", 13_500, 900),
        "B789" to Modelo("Boeing 787-9 Dreamliner", "280 a 300", "2 turbofán", 14_000, 900, "Ventanillas más grandes que se oscurecen con un botón"),
        "B78X" to Modelo("Boeing 787-10 Dreamliner", "320 a 340", "2 turbofán", 11_900, 900),
        "B744" to Modelo("Boeing 747-400", "400 a 420", "4 turbofán", 13_400, 910, "La \"reina de los cielos\""),
        "B748" to Modelo("Boeing 747-8", "410 a 470", "4 turbofán", 14_300, 910),
        "E190" to Modelo("Embraer 190", "96 a 114", "2 turbofán", 4_500, 830, "Hecho en Brasil"),
        "E195" to Modelo("Embraer 195", "100 a 124", "2 turbofán", 4_200, 830, "Hecho en Brasil"),
        "E290" to Modelo("Embraer 190-E2", "96 a 114", "2 turbofán", 5_300, 830),
        "E295" to Modelo("Embraer 195-E2", "120 a 146", "2 turbofán", 4_800, 830),
        "AT72" to Modelo("ATR 72", "68 a 74", "2 turbohélice", 1_500, 510),
        "AT76" to Modelo("ATR 72-600", "68 a 78", "2 turbohélice", 1_500, 510),
        "DH8D" to Modelo("De Havilland Dash 8-400", "68 a 82", "2 turbohélice", 2_000, 660),
        "CRJ2" to Modelo("Bombardier CRJ-200", "50", "2 turbofán", 3_000, 810),
        "CRJ9" to Modelo("Bombardier CRJ-900", "76 a 90", "2 turbofán", 2_900, 830),
        "SF34" to Modelo("Saab 340", "30 a 36", "2 turbohélice", 1_700, 520),
        "C130" to Modelo("Lockheed C-130 Hércules", "hasta 92 soldados", "4 turbohélice", 3_800, 540, "Avión de transporte militar"),
        "C30J" to Modelo("Lockheed C-130J Super Hércules", "hasta 128 soldados", "4 turbohélice", 3_300, 640, "Avión de transporte militar"),
        "B350" to Modelo("Beechcraft King Air 350", "8 a 11", "2 turbohélice", 3_300, 560),
        "BE20" to Modelo("Beechcraft King Air 200", "7 a 9", "2 turbohélice", 2_800, 530),
        "PC12" to Modelo("Pilatus PC-12", "6 a 9", "1 turbohélice", 3_400, 520),
        "C208" to Modelo("Cessna 208 Caravan", "9 a 13", "1 turbohélice", 1_700, 340),
        "C172" to Modelo("Cessna 172", "3 (más el piloto)", "1 a pistón", 1_200, 220, "La avioneta más fabricada de la historia"),
        "LJ45" to Modelo("Learjet 45", "8 a 9", "2 turbofán", 3_600, 860, "Jet ejecutivo"),
        "E35L" to Modelo("Embraer Legacy 600", "13 a 14", "2 turbofán", 6_800, 830, "Jet ejecutivo"),
    )

    fun buscar(tipo: String?): Modelo? = tipo?.uppercase()?.let { tabla[it] }

    private val aerolineas = mapOf(
        "ARG" to "Aerolíneas Argentinas", "AUT" to "Austral", "JES" to "JetSMART Argentina",
        "JAT" to "JetSMART Chile", "FBZ" to "Flybondi", "ANS" to "Andes Líneas Aéreas",
        "LXP" to "LATAM Chile", "LAN" to "LATAM Chile", "LPE" to "LATAM Perú", "TAM" to "LATAM Brasil",
        "LNE" to "LATAM Ecuador", "LCO" to "LATAM Cargo", "SKU" to "Sky Airline", "SKX" to "Sky Airline",
        "AZU" to "Azul", "GLO" to "Gol", "CMP" to "Copa Airlines", "AVA" to "Avianca",
        "BOV" to "Boliviana de Aviación", "AAL" to "American Airlines", "DAL" to "Delta",
        "UAL" to "United Airlines", "IBE" to "Iberia", "AEA" to "Air Europa", "AFR" to "Air France",
        "KLM" to "KLM", "DLH" to "Lufthansa", "BAW" to "British Airways", "ITY" to "ITA Airways",
        "QTR" to "Qatar Airways", "UAE" to "Emirates", "ETH" to "Ethiopian Airlines",
    )

    /** Aerolínea a partir del número de vuelo (las 3 primeras letras). */
    fun aerolinea(vuelo: String?): String? {
        val v = vuelo?.trim()?.uppercase() ?: return null
        if (v.length < 4 || !v.take(3).all { it.isLetter() } || !v[3].isDigit()) return null
        return aerolineas[v.take(3)]
    }
}

/** Texto del aviso cuando un avión pasa por Mendoza. */
fun textoAviso(a: Avion, ruta: Ruta? = null): Pair<String, String> {
    val mod = Modelos.buscar(a.tipo)
    val aero = Modelos.aerolinea(a.vuelo) ?: a.operador
    val titulo = buildString {
        if (a.emergencia != null) append("🚨 ").append(a.squawk).append(" EMERGENCIA sobre Mendoza: ").append(a.titulo)
        else append("✈ Pasa sobre Mendoza: ").append(a.titulo)
        aero?.let { append(" · ").append(it) }
    }
    val altura = when {
        a.enTierra -> "en tierra"
        a.altitudMetros != null -> "${"%,d".format(a.altitudMetros).replace(',', '.')} m"
        else -> "altura desconocida"
    }
    val tendencia = a.ascensoMs?.let { if (it > 1) ", subiendo" else if (it < -1) ", bajando" else "" } ?: ""
    val cuerpo = buildString {
        a.emergencia?.let { append("Está declarando: ").append(it).append('\n') }
        ruta?.let { append(it.texto).append('\n') }
        append(mod?.nombre ?: a.descripcion ?: a.tipo ?: "Modelo desconocido")
        a.matricula?.let { append(" · ").append(it) }
        a.pais?.let { append(" (").append(it).append(")") }
        append('\n')
        mod?.let {
            append("Capacidad: ").append(it.pasajeros)
            if (!it.pasajeros.contains("soldados") && !it.pasajeros.contains("piloto")) append(" pasajeros")
            append(" · ").append(it.motores).append('\n')
            append("Alcance ${"%,d".format(it.alcanceKm).replace(',', '.')} km · crucero ${it.cruceroKmh} km/h\n")
        }
        append("Ahora: ").append(altura).append(tendencia)
        a.velocidadKmh?.let { append(" · ").append(it).append(" km/h") }
        a.rumbo?.let { append(" · rumbo ").append(puntoCardinal(it)) }
        mod?.dato?.let { append('\n').append("Dato: ").append(it) }
        if (a.militar) append("\nAvión MILITAR")
    }
    return titulo to cuerpo
}
