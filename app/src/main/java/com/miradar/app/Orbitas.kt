package com.miradar.app

import org.json.JSONArray
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Satélites: cálculo de órbitas con SGP4 (el mismo método que usa la NORAD/CelesTrak).
 * Es la versión para satélites cercanos a la Tierra (vuelta de menos de 225 minutos),
 * que son los que se ven a simple vista: la Estación Espacial, Tiangong, etc.
 * Este archivo no usa nada de Android, así se puede probar con tests comunes.
 */

/** Datos de un satélite tal como los da CelesTrak (formato OMM / JSON). */
data class Elementos(
    val nombre: String,
    val norad: Int,
    val epocaMs: Long,         // hora de los datos, en milisegundos UTC
    val vueltasPorDia: Double,
    val excentricidad: Double,
    val inclinacion: Double,   // grados
    val nodo: Double,          // ascensión recta del nodo, grados
    val perigeo: Double,       // argumento del perigeo, grados
    val anomalia: Double,      // anomalía media, grados
    val bstar: Double,
) {
    val minutosPorVuelta: Double get() = 1440.0 / vueltasPorDia
    /** SGP4 simple solo sirve para órbitas bajas. */
    val cercano: Boolean get() = minutosPorVuelta < 225.0
}

object Omm {
    /** Lee la lista JSON de CelesTrak (gp.php?...&FORMAT=json). */
    fun parsear(json: String): List<Elementos> {
        val a = JSONArray(json)
        val salida = ArrayList<Elementos>(a.length())
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val e = runCatching {
                Elementos(
                    nombre = o.getString("OBJECT_NAME").trim(),
                    norad = o.getInt("NORAD_CAT_ID"),
                    epocaMs = epocaAMs(o.getString("EPOCH")),
                    vueltasPorDia = o.getDouble("MEAN_MOTION"),
                    excentricidad = o.getDouble("ECCENTRICITY"),
                    inclinacion = o.getDouble("INCLINATION"),
                    nodo = o.getDouble("RA_OF_ASC_NODE"),
                    perigeo = o.getDouble("ARG_OF_PERICENTER"),
                    anomalia = o.getDouble("MEAN_ANOMALY"),
                    bstar = o.optDouble("BSTAR", 0.0),
                )
            }.getOrNull() ?: continue
            if (e.cercano) salida.add(e)
        }
        return salida
    }

    /** "2026-12-08T12:34:56.123456" (UTC) → milisegundos. */
    fun epocaAMs(t: String): Long {
        val fecha = t.substringBefore('T')
        val hora = t.substringAfter('T', "00:00:00").trimEnd('Z')
        val (y, m, d) = fecha.split('-').map { it.toInt() }
        val partes = hora.split(':')
        val hh = partes.getOrNull(0)?.toInt() ?: 0
        val mi = partes.getOrNull(1)?.toInt() ?: 0
        val ss = partes.getOrNull(2)?.toDouble() ?: 0.0
        val dias = diasDesde1970(y, m, d)
        return dias * 86_400_000L + hh * 3_600_000L + mi * 60_000L + Math.round(ss * 1000.0)
    }

    private fun diasDesde1970(y0: Int, m: Int, d: Int): Long {
        // algoritmo de Howard Hinnant (días civiles)
        val y = if (m <= 2) y0 - 1 else y0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }
}

/** Posición en el sistema TEME (km) y velocidad (km/s). */
class Estado(val x: Double, val y: Double, val z: Double, val vx: Double, val vy: Double, val vz: Double) {
    val velocidadKms: Double get() = sqrt(vx * vx + vy * vy + vz * vz)
}

/** Propagador SGP4 (constantes WGS-72, como CelesTrak). */
class Sgp4(val e: Elementos) {
    private val mu = 398600.8
    private val re = 6378.135
    private val xke = 60.0 / sqrt(re * re * re / mu)
    private val j2 = 0.001082616
    private val j3 = -0.00000253881
    private val j4 = -0.00000165597
    private val j3oj2 = j3 / j2
    private val x2o3 = 2.0 / 3.0
    private val dosPi = 2 * PI

    private val ecco = e.excentricidad
    private val inclo = Math.toRadians(e.inclinacion)
    private val nodeo = Math.toRadians(e.nodo)
    private val argpo = Math.toRadians(e.perigeo)
    private val mo = Math.toRadians(e.anomalia)
    private val bstar = e.bstar

    private val noUnkozai: Double
    private val isimp: Boolean
    private val aycof: Double; private val con41: Double; private val cc1: Double; private val cc4: Double
    private val cc5: Double; private val d2: Double; private val d3: Double; private val d4: Double
    private val delmo: Double; private val eta: Double; private val argpdot: Double; private val omgcof: Double
    private val sinmao: Double; private val t2cof: Double; private val t3cof: Double; private val t4cof: Double
    private val t5cof: Double; private val x1mth2: Double; private val x7thm1: Double; private val mdot: Double
    private val nodedot: Double; private val xlcof: Double; private val xmcof: Double; private val nodecf: Double

    init {
        val noKozai = e.vueltasPorDia * dosPi / 1440.0
        // --- initl ---
        val eccsq = ecco * ecco
        val omeosq = 1 - eccsq
        val rteosq = sqrt(omeosq)
        val cosio = cos(inclo)
        val cosio2 = cosio * cosio
        val ak = (xke / noKozai).pow(x2o3)
        val d1 = 0.75 * j2 * (3 * cosio2 - 1) / (rteosq * omeosq)
        var del = d1 / (ak * ak)
        val adel = ak * (1 - del * del - del * (1.0 / 3.0 + 134 * del * del / 81))
        del = d1 / (adel * adel)
        noUnkozai = noKozai / (1 + del)
        val ao = (xke / noUnkozai).pow(x2o3)
        val sinio = sin(inclo)
        val po = ao * omeosq
        val con42 = 1 - 5 * cosio2
        con41 = -con42 - cosio2 - cosio2
        val posq = po * po
        val rp = ao * (1 - ecco)

        // --- sgp4init ---
        val ss = 78.0 / re + 1
        val qzms2t = ((120.0 - 78.0) / re).pow(4)
        isimp = rp < (220.0 / re + 1)
        var sfour = ss
        var qzms24 = qzms2t
        val perige = (rp - 1) * re
        if (perige < 156) {
            sfour = if (perige < 98) 20.0 else perige - 78
            qzms24 = ((120 - sfour) / re).pow(4)
            sfour = sfour / re + 1
        }
        val pinvsq = 1 / posq
        val tsi = 1 / (ao - sfour)
        eta = ao * ecco * tsi
        val etasq = eta * eta
        val eeta = ecco * eta
        val psisq = abs(1 - etasq)
        val coef = qzms24 * tsi.pow(4)
        val coef1 = coef / psisq.pow(3.5)
        val cc2 = coef1 * noUnkozai * (ao * (1 + 1.5 * etasq + eeta * (4 + etasq)) +
            0.375 * j2 * tsi / psisq * con41 * (8 + 3 * etasq * (8 + etasq)))
        cc1 = bstar * cc2
        val cc3 = if (ecco > 1.0e-4) -2 * coef * tsi * j3oj2 * noUnkozai * sinio / ecco else 0.0
        x1mth2 = 1 - cosio2
        cc4 = 2 * noUnkozai * coef1 * ao * omeosq * (eta * (2 + 0.5 * etasq) + ecco * (0.5 + 2 * etasq) -
            j2 * tsi / (ao * psisq) * (-3 * con41 * (1 - 2 * eeta + etasq * (1.5 - 0.5 * eeta)) +
                0.75 * x1mth2 * (2 * etasq - eeta * (1 + etasq)) * cos(2 * argpo)))
        cc5 = 2 * coef1 * ao * omeosq * (1 + 2.75 * (etasq + eeta) + eeta * etasq)
        val cosio4 = cosio2 * cosio2
        val temp1 = 1.5 * j2 * pinvsq * noUnkozai
        val temp2 = 0.5 * temp1 * j2 * pinvsq
        val temp3 = -0.46875 * j4 * pinvsq * pinvsq * noUnkozai
        mdot = noUnkozai + 0.5 * temp1 * rteosq * con41 + 0.0625 * temp2 * rteosq * (13 - 78 * cosio2 + 137 * cosio4)
        argpdot = -0.5 * temp1 * con42 + 0.0625 * temp2 * (7 - 114 * cosio2 + 395 * cosio4) +
            temp3 * (3 - 36 * cosio2 + 49 * cosio4)
        val xhdot1 = -temp1 * cosio
        nodedot = xhdot1 + (0.5 * temp2 * (4 - 19 * cosio2) + 2 * temp3 * (3 - 7 * cosio2)) * cosio
        omgcof = bstar * cc3 * cos(argpo)
        xmcof = if (ecco > 1.0e-4) -x2o3 * coef * bstar / eeta else 0.0
        nodecf = 3.5 * omeosq * xhdot1 * cc1
        t2cof = 1.5 * cc1
        xlcof = if (abs(cosio + 1) > 1.5e-12) -0.25 * j3oj2 * sinio * (3 + 5 * cosio) / (1 + cosio)
        else -0.25 * j3oj2 * sinio * (3 + 5 * cosio) / 1.5e-12
        aycof = -0.5 * j3oj2 * sinio
        delmo = (1 + eta * cos(mo)).pow(3)
        sinmao = sin(mo)
        x7thm1 = 7 * cosio2 - 1
        if (!isimp) {
            val cc1sq = cc1 * cc1
            d2 = 4 * ao * tsi * cc1sq
            val temp = d2 * tsi * cc1 / 3
            d3 = (17 * ao + sfour) * temp
            d4 = 0.5 * temp * ao * tsi * (221 * ao + 31 * sfour) * cc1
            t3cof = d2 + 2 * cc1sq
            t4cof = 0.25 * (3 * d3 + cc1 * (12 * d2 + 10 * cc1sq))
            t5cof = 0.2 * (3 * d4 + 12 * cc1 * d3 + 6 * d2 * d2 + 15 * cc1sq * (2 * d2 + cc1sq))
        } else {
            d2 = 0.0; d3 = 0.0; d4 = 0.0; t3cof = 0.0; t4cof = 0.0; t5cof = 0.0
        }
    }

    /** Posición a [t] minutos de la época. Devuelve null si el satélite ya cayó o los datos no sirven. */
    fun propagar(t: Double): Estado? {
        val xmdf = mo + mdot * t
        val argpdf = argpo + argpdot * t
        val nodedf = nodeo + nodedot * t
        var argpm = argpdf
        var mm = xmdf
        val t2 = t * t
        var nodem = nodedf + nodecf * t2
        var tempa = 1 - cc1 * t
        var tempe = bstar * cc4 * t
        var templ = t2cof * t2
        if (!isimp) {
            val delomg = omgcof * t
            val delmtemp = 1 + eta * cos(xmdf)
            val delm = xmcof * (delmtemp * delmtemp * delmtemp - delmo)
            val temp = delomg + delm
            mm = xmdf + temp
            argpm = argpdf - temp
            val t3 = t2 * t
            val t4 = t3 * t
            tempa = tempa - d2 * t2 - d3 * t3 - d4 * t4
            tempe += bstar * cc5 * (sin(mm) - sinmao)
            templ += t3cof * t3 + t4 * (t4cof + t * t5cof)
        }
        val am = (xke / noUnkozai).pow(x2o3) * tempa * tempa
        val nm = xke / am.pow(1.5)
        var em = ecco - tempe
        if (em >= 1.0 || em < -0.001) return null
        if (em < 1.0e-6) em = 1.0e-6
        mm += noUnkozai * templ
        var xlm = mm + argpm + nodem
        nodem = mod(nodem); argpm = mod(argpm); xlm = mod(xlm)
        mm = mod(xlm - argpm - nodem)

        val sinip = sin(inclo); val cosip = cos(inclo)
        // --- largo período ---
        val axnl = em * cos(argpm)
        var temp = 1 / (am * (1 - em * em))
        val aynl = em * sin(argpm) + temp * aycof
        val xl = mm + argpm + nodem + temp * xlcof * axnl
        // --- ecuación de Kepler ---
        val u = mod(xl - nodem)
        var eo1 = u
        var tem5 = 9999.9
        var ktr = 1
        var sineo1 = 0.0; var coseo1 = 0.0
        while (abs(tem5) >= 1.0e-12 && ktr <= 10) {
            sineo1 = sin(eo1); coseo1 = cos(eo1)
            tem5 = 1 - coseo1 * axnl - sineo1 * aynl
            tem5 = (u - aynl * coseo1 + axnl * sineo1 - eo1) / tem5
            if (abs(tem5) >= 0.95) tem5 = if (tem5 > 0) 0.95 else -0.95
            eo1 += tem5
            ktr++
        }
        // --- corto período ---
        val ecose = axnl * coseo1 + aynl * sineo1
        val esine = axnl * sineo1 - aynl * coseo1
        val el2 = axnl * axnl + aynl * aynl
        val pl = am * (1 - el2)
        if (pl < 0) return null
        val rl = am * (1 - ecose)
        val rdotl = sqrt(am) * esine / rl
        val rvdotl = sqrt(pl) / rl
        val betal = sqrt(1 - el2)
        temp = esine / (1 + betal)
        val sinu = am / rl * (sineo1 - aynl - axnl * temp)
        val cosu = am / rl * (coseo1 - axnl + aynl * temp)
        var su = atan2(sinu, cosu)
        val sin2u = (cosu + cosu) * sinu
        val cos2u = 1 - 2 * sinu * sinu
        temp = 1 / pl
        val temp1 = 0.5 * j2 * temp
        val temp2 = temp1 * temp
        val mrt = rl * (1 - 1.5 * temp2 * betal * con41) + 0.5 * temp1 * x1mth2 * cos2u
        su -= 0.25 * temp2 * x7thm1 * sin2u
        val xnode = nodem + 1.5 * temp2 * cosip * sin2u
        val xinc = inclo + 1.5 * temp2 * cosip * sinip * cos2u
        val mvt = rdotl - nm * temp1 * x1mth2 * sin2u / xke
        val rvdot = rvdotl + nm * temp1 * (x1mth2 * cos2u + 1.5 * con41) / xke
        if (mrt < 1.0) return null // ya cayó
        val sinsu = sin(su); val cossu = cos(su)
        val snod = sin(xnode); val cnod = cos(xnode)
        val sini = sin(xinc); val cosi = cos(xinc)
        val xmx = -snod * cosi
        val xmy = cnod * cosi
        val ux = xmx * sinsu + cnod * cossu
        val uy = xmy * sinsu + snod * cossu
        val uz = sini * sinsu
        val vx = xmx * cossu - cnod * sinsu
        val vy = xmy * cossu - snod * sinsu
        val vz = sini * cossu
        val vkms = re * xke / 60.0
        return Estado(
            mrt * ux * re, mrt * uy * re, mrt * uz * re,
            (mvt * ux + rvdot * vx) * vkms, (mvt * uy + rvdot * vy) * vkms, (mvt * uz + rvdot * vz) * vkms,
        )
    }

    /** Posición en una hora dada (ms UTC). */
    fun en(ms: Long): Estado? = propagar((ms - e.epocaMs) / 60_000.0)

    private fun mod(x: Double): Double { val r = x % dosPi; return if (r < 0) r + dosPi else r }
}

/** Punto sobre la Tierra debajo del satélite. */
data class PuntoSat(val lat: Double, val lon: Double, val altKm: Double, val velKmh: Double)

/** Cómo se ve el satélite desde un lugar: elevación sobre el horizonte y dirección. */
data class Mirada(val elevacion: Double, val azimut: Double, val distanciaKm: Double)

/** Un paso del satélite sobre tu cielo. */
data class Paso(
    val inicioMs: Long, val maxMs: Long, val finMs: Long,
    val elevMax: Double, val azInicio: Double, val azFin: Double,
    val visible: Boolean, // se ve a simple vista: vos de noche y el satélite iluminado por el sol
)

object Geo {
    private const val A = 6378.137            // radio ecuatorial WGS-84 (km)
    private const val F = 1 / 298.257223563
    private const val E2 = F * (2 - F)

    /** Hora sideral de Greenwich (radianes) para un instante en ms UTC. */
    fun gmst(ms: Long): Double {
        val jd = ms / 86_400_000.0 + 2440587.5
        val tut1 = (jd - 2451545.0) / 36525.0
        var temp = -6.2e-6 * tut1 * tut1 * tut1 + 0.093104 * tut1 * tut1 +
            (876600.0 * 3600 + 8640184.812866) * tut1 + 67310.54841
        temp = Math.toRadians(temp / 240.0) % (2 * PI)
        return if (temp < 0) temp + 2 * PI else temp
    }

    /** Pasa de TEME (gira con las estrellas) a coordenadas fijas a la Tierra. */
    fun aTierra(x: Double, y: Double, z: Double, ms: Long): DoubleArray {
        val g = gmst(ms)
        return doubleArrayOf(cos(g) * x + sin(g) * y, -sin(g) * x + cos(g) * y, z)
    }

    fun puntoDebajo(s: Estado, ms: Long): PuntoSat {
        val (x, y, z) = aTierra(s.x, s.y, s.z, ms).let { Triple(it[0], it[1], it[2]) }
        val lon = Math.toDegrees(atan2(y, x))
        val p = sqrt(x * x + y * y)
        var lat = atan2(z, p * (1 - E2))
        var alt = 0.0
        repeat(5) {
            val n = A / sqrt(1 - E2 * sin(lat) * sin(lat))
            alt = p / cos(lat) - n
            lat = atan2(z, p * (1 - E2 * n / (n + alt)))
        }
        return PuntoSat(Math.toDegrees(lat), lon, alt, s.velocidadKms * 3600)
    }

    /** Coordenadas fijas a la Tierra de un lugar (km). */
    fun lugar(lat: Double, lon: Double, altKm: Double = 0.0): DoubleArray {
        val la = Math.toRadians(lat); val lo = Math.toRadians(lon)
        val n = A / sqrt(1 - E2 * sin(la) * sin(la))
        return doubleArrayOf((n + altKm) * cos(la) * cos(lo), (n + altKm) * cos(la) * sin(lo), (n * (1 - E2) + altKm) * sin(la))
    }

    /** Elevación y azimut de un punto (coordenadas fijas a la Tierra, km) visto desde lat/lon. */
    fun mirar(lat: Double, lon: Double, obs: DoubleArray, objetivo: DoubleArray): Mirada {
        val dx = objetivo[0] - obs[0]; val dy = objetivo[1] - obs[1]; val dz = objetivo[2] - obs[2]
        val la = Math.toRadians(lat); val lo = Math.toRadians(lon)
        // al sur, al este y hacia arriba
        val sur = sin(la) * cos(lo) * dx + sin(la) * sin(lo) * dy - cos(la) * dz
        val este = -sin(lo) * dx + cos(lo) * dy
        val arriba = cos(la) * cos(lo) * dx + cos(la) * sin(lo) * dy + sin(la) * dz
        val d = sqrt(dx * dx + dy * dy + dz * dz)
        val elev = Math.toDegrees(asin(arriba / d))
        var az = Math.toDegrees(atan2(este, -sur))
        if (az < 0) az += 360.0
        return Mirada(elev, az, d)
    }

    /** Dirección al sol en TEME (vector unitario), fórmula de baja precisión. */
    fun solTeme(ms: Long): DoubleArray {
        val n = ms / 86_400_000.0 + 2440587.5 - 2451545.0
        val l = Math.toRadians((280.460 + 0.9856474 * n) % 360)
        val g = Math.toRadians((357.528 + 0.9856003 * n) % 360)
        val lambda = l + Math.toRadians(1.915) * sin(g) + Math.toRadians(0.020) * sin(2 * g)
        val eps = Math.toRadians(23.439 - 0.0000004 * n)
        return doubleArrayOf(cos(lambda), cos(eps) * sin(lambda), sin(eps) * sin(lambda))
    }

    /** ¿Le da el sol al satélite? (sombra de la Tierra como cilindro) */
    fun iluminado(s: Estado, ms: Long): Boolean {
        val sol = solTeme(ms)
        val proy = s.x * sol[0] + s.y * sol[1] + s.z * sol[2]
        if (proy > 0) return true
        val px = s.x - proy * sol[0]; val py = s.y - proy * sol[1]; val pz = s.z - proy * sol[2]
        return sqrt(px * px + py * py + pz * pz) > A
    }

    /** Elevación del sol en un lugar (grados). */
    fun elevacionSol(lat: Double, lon: Double, ms: Long): Double {
        val s = solTeme(ms)
        val t = aTierra(s[0] * 149_597_870.0, s[1] * 149_597_870.0, s[2] * 149_597_870.0, ms)
        return mirar(lat, lon, lugar(lat, lon), t).elevacion
    }
}

object Pasos {
    private const val PASO_MS = 30_000L

    fun mirada(p: Sgp4, lat: Double, lon: Double, obs: DoubleArray, ms: Long): Mirada? {
        val s = p.en(ms) ?: return null
        return Geo.mirar(lat, lon, obs, Geo.aTierra(s.x, s.y, s.z, ms))
    }

    /** Busca los próximos pasos por encima de [elevMin] grados, desde [desdeMs] durante [horas] horas. */
    fun buscar(p: Sgp4, lat: Double, lon: Double, desdeMs: Long, horas: Int = 48, elevMin: Double = 10.0, max: Int = 8): List<Paso> {
        val obs = Geo.lugar(lat, lon)
        fun elev(ms: Long) = mirada(p, lat, lon, obs, ms)?.elevacion ?: -90.0
        /** Punto exacto (al segundo) donde cruza [elevMin] entre a y b. */
        fun cruce(a0: Long, b0: Long): Long {
            var a = a0; var b = b0
            val subiendo = elev(a) < elevMin
            while (b - a > 1_000) {
                val m = (a + b) / 2
                if ((elev(m) >= elevMin) == subiendo) b = m else a = m
            }
            return b
        }
        val salida = ArrayList<Paso>()
        val fin = desdeMs + horas * 3_600_000L
        var t = desdeMs
        var antes = elev(t)
        // si ya está arriba, retrocede hasta el comienzo del paso
        if (antes >= elevMin) {
            var r = t
            while (elev(r - PASO_MS) >= elevMin && desdeMs - r < 30 * 60_000L) r -= PASO_MS
            t = r - PASO_MS; antes = elev(t)
        }
        while (t < fin && salida.size < max) {
            val sig = t + PASO_MS
            val ahora = elev(sig)
            if (antes < elevMin && ahora >= elevMin) {
                val inicio = cruce(t, sig)
                var u = sig
                var maxE = ahora; var maxT = sig
                while (elev(u + PASO_MS) >= elevMin && u - inicio < 30 * 60_000L) {
                    u += PASO_MS
                    val e = elev(u)
                    if (e > maxE) { maxE = e; maxT = u }
                }
                val fin2 = cruce(u, u + PASO_MS)
                // afina el punto más alto
                var a = maxOf(inicio, maxT - PASO_MS); var b = minOf(fin2, maxT + PASO_MS)
                while (b - a > 2_000) {
                    val m1 = a + (b - a) / 3; val m2 = b - (b - a) / 3
                    if (elev(m1) < elev(m2)) a = m1 else b = m2
                }
                maxT = (a + b) / 2; maxE = elev(maxT)
                // visible: vos de noche (sol 6° abajo del horizonte) y el satélite al sol
                var visible = false
                var k = inicio
                while (k <= fin2 && !visible) {
                    val s = p.en(k)
                    if (s != null && Geo.elevacionSol(lat, lon, k) < -6.0 && Geo.iluminado(s, k)) visible = true
                    k += 20_000L
                }
                salida.add(
                    Paso(
                        inicio, maxT, fin2, maxE,
                        mirada(p, lat, lon, obs, inicio)?.azimut ?: 0.0,
                        mirada(p, lat, lon, obs, fin2)?.azimut ?: 0.0,
                        visible,
                    )
                )
                t = fin2; antes = elev(t)
                continue
            }
            t = sig; antes = ahora
        }
        return salida
    }
}

/** Traza en el piso: puntos (lat, lon) cada minuto, cortada donde cruza el meridiano 180. */
fun trazaSatelite(p: Sgp4, desdeMs: Long, hastaMs: Long, cadaMs: Long = 60_000L): List<List<Pair<Double, Double>>> {
    val tramos = ArrayList<List<Pair<Double, Double>>>()
    var actual = ArrayList<Pair<Double, Double>>()
    var t = desdeMs
    var lonAntes: Double? = null
    while (t <= hastaMs) {
        val s = p.en(t)
        if (s != null) {
            val pt = Geo.puntoDebajo(s, t)
            if (lonAntes != null && abs(pt.lon - lonAntes) > 180) {
                if (actual.size > 1) tramos.add(actual)
                actual = ArrayList()
            }
            actual.add(pt.lat to pt.lon)
            lonAntes = pt.lon
        }
        t += cadaMs
    }
    if (actual.size > 1) tramos.add(actual)
    return tramos
}

/** Nombre más amigable para los satélites conocidos. */
fun nombreSatelite(e: Elementos): String = when {
    e.norad == 25544 -> "Estación Espacial Internacional (ISS)"
    e.nombre.startsWith("CSS (TIANHE") -> "Estación espacial china Tiangong"
    else -> e.nombre
}

/** Punto cardinal corto desde un azimut. */
fun rumboCorto(az: Double): String {
    val nombres = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
    return nombres[(floor((az + 22.5) / 45.0).toInt() % 8 + 8) % 8]
}
