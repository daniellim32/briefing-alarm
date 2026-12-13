package com.briefing.alarm

import kotlin.math.*

/** 위경도(WGS84) → 기상청 격자(nx, ny), 에어코리아 TM 좌표 변환. */
object GeoConvert {

    /** 기상청 단기예보 격자 (Lambert Conformal Conic, 5km). 서울시청 → (60, 127). */
    fun toKmaGrid(lat: Double, lon: Double): Pair<Int, Int> {
        val re0 = 6371.00877
        val grid = 5.0
        val slat1 = 30.0 * PI / 180
        val slat2 = 60.0 * PI / 180
        val olon = 126.0 * PI / 180
        val olat = 38.0 * PI / 180
        val xo = 43.0
        val yo = 136.0
        val re = re0 / grid

        var sn = tan(PI * 0.25 + slat2 * 0.5) / tan(PI * 0.25 + slat1 * 0.5)
        sn = ln(cos(slat1) / cos(slat2)) / ln(sn)
        var sf = tan(PI * 0.25 + slat1 * 0.5)
        sf = sf.pow(sn) * cos(slat1) / sn
        var ro = tan(PI * 0.25 + olat * 0.5)
        ro = re * sf / ro.pow(sn)

        var ra = tan(PI * 0.25 + lat * PI / 180 * 0.5)
        ra = re * sf / ra.pow(sn)
        var theta = lon * PI / 180 - olon
        if (theta > PI) theta -= 2.0 * PI
        if (theta < -PI) theta += 2.0 * PI
        theta *= sn
        val x = floor(ra * sin(theta) + xo + 0.5).toInt()
        val y = floor(ro - ra * cos(theta) + yo + 0.5).toInt()
        return x to y
    }

    /**
     * 에어코리아 근접측정소 조회용 TM 좌표 (중부원점: 위도 38°, 경도 127°,
     * 가산 X 200,000m / Y 500,000m, GRS80). 가장 가까운 측정소를 고르는 용도라
     * 타원체 차이(수백 m)는 결과에 영향이 거의 없습니다.
     */
    fun toTm(lat: Double, lon: Double): Pair<Double, Double> {
        val a = 6378137.0
        val f = 1 / 298.257222101
        val k0 = 1.0
        val lat0 = 38.0 * PI / 180
        val lon0 = 127.0 * PI / 180
        val fe = 200000.0
        val fn = 500000.0

        val e2 = f * (2 - f)
        val ep2 = e2 / (1 - e2)
        fun m(phi: Double): Double {
            val e4 = e2 * e2
            val e6 = e4 * e2
            return a * ((1 - e2 / 4 - 3 * e4 / 64 - 5 * e6 / 256) * phi
                    - (3 * e2 / 8 + 3 * e4 / 32 + 45 * e6 / 1024) * sin(2 * phi)
                    + (15 * e4 / 256 + 45 * e6 / 1024) * sin(4 * phi)
                    - (35 * e6 / 3072) * sin(6 * phi))
        }

        val phi = lat * PI / 180
        val lam = lon * PI / 180
        val n = a / sqrt(1 - e2 * sin(phi).pow(2))
        val t = tan(phi).pow(2)
        val c = ep2 * cos(phi).pow(2)
        val aa = (lam - lon0) * cos(phi)

        val x = fe + k0 * n * (aa + (1 - t + c) * aa.pow(3) / 6 +
                (5 - 18 * t + t * t + 72 * c - 58 * ep2) * aa.pow(5) / 120)
        val y = fn + k0 * (m(phi) - m(lat0) + n * tan(phi) * (aa * aa / 2 +
                (5 - t + 9 * c + 4 * c * c) * aa.pow(4) / 24 +
                (61 - 58 * t + t * t + 600 * c - 330 * ep2) * aa.pow(6) / 720))
        return x to y
    }
}
