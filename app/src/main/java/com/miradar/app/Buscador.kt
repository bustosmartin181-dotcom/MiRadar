package com.miradar.app

/** Qué quiso buscar el usuario. */
sealed class Busqueda {
    /** Código de vuelo: puede corresponder a varios códigos de radio (ej. LA800 → LAN800, LXP800, TAM800). */
    data class Vuelo(val codigos: List<String>) : Busqueda()
    data class RutaAB(val desde: String, val hasta: String) : Busqueda()
    data class Texto(val texto: String) : Busqueda()
}

/** Código de pasaje (IATA, 2 letras) → código de radio (OACI, 3 letras) de las aerolíneas. */
private val IATA_A_OACI = mapOf(
    "AR" to listOf("ARG"), "AU" to listOf("AUT"), "WJ" to listOf("JES"), "JA" to listOf("JAT"), "FO" to listOf("FBZ"),
    "OY" to listOf("ANS"), "LA" to listOf("LAN", "LXP", "TAM"), "LP" to listOf("LPE"), "XL" to listOf("LNE"),
    "JJ" to listOf("TAM"), "H2" to listOf("SKU"), "G3" to listOf("GLO"), "AD" to listOf("AZU"), "CM" to listOf("CMP"),
    "AV" to listOf("AVA"), "OB" to listOf("BOV"), "AA" to listOf("AAL"), "DL" to listOf("DAL"), "UA" to listOf("UAL"),
    "IB" to listOf("IBE"), "UX" to listOf("AEA"), "AF" to listOf("AFR"), "KL" to listOf("KLM"), "LH" to listOf("DLH"),
    "BA" to listOf("BAW"), "AZ" to listOf("ITY"), "QR" to listOf("QTR"), "EK" to listOf("UAE"), "ET" to listOf("ETH"),
)

private val RX_RUTA = Regex("^([A-Z]{3})\\s*(?:-|–|>|\\s)\\s*([A-Z]{3})$")
private val RX_OACI = Regex("^([A-Z]{3})\\s?0*(\\d{1,4}[A-Z]?)$")
private val RX_IATA = Regex("^([A-Z][A-Z0-9]|[0-9][A-Z])\\s?0*(\\d{1,4}[A-Z]?)$")

fun interpretarBusqueda(entrada: String): Busqueda {
    val t = entrada.trim().uppercase()
    RX_RUTA.matchEntire(t)?.let { return Busqueda.RutaAB(it.groupValues[1], it.groupValues[2]) }
    RX_OACI.matchEntire(t)?.let { return Busqueda.Vuelo(listOf(it.groupValues[1] + it.groupValues[2])) }
    RX_IATA.matchEntire(t)?.let { m ->
        IATA_A_OACI[m.groupValues[1]]?.let { lista -> return Busqueda.Vuelo(lista.map { it + m.groupValues[2] }) }
    }
    return Busqueda.Texto(entrada.trim())
}

/** Aviones del mapa que coinciden con un vuelo (por código, matrícula) */
fun buscarEnMapa(b: Busqueda, aviones: List<Avion>, rutaDe: (String?) -> Ruta?): List<Avion> = when (b) {
    is Busqueda.Vuelo -> aviones.filter { a -> a.vuelo?.uppercase() in b.codigos }
    is Busqueda.RutaAB -> aviones.filter { a ->
        val r = rutaDe(a.vuelo) ?: return@filter false
        r.origen.codigo == b.desde && r.destino.codigo == b.hasta
    }
    is Busqueda.Texto -> {
        val t = b.texto.uppercase().replace(" ", "")
        if (t.length < 3) emptyList() else aviones.filter { a ->
            a.matricula?.uppercase()?.replace("-", "") == t.replace("-", "") || a.hex.equals(t, ignoreCase = true) ||
                a.vuelo?.uppercase() == t
        }
    }
}
