package com.pocketalgo.vision

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max

data class OpticalCandle(
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val bull: Boolean
)

data class SignalResult(
    val direction: String,
    val score: Int,
    val candleCount: Int,
    val bullCount: Int,
    val bearCount: Int,
    val reason: String,
    val breakdown: String,
    val isConflict: Boolean,
    val marketRegime: String,
    val mtfStatus: String,
    val positionStatus: String // لوصف موقع السعر (قريب من الدعم أو المقاومة)
)

object ChartOpticalAnalyzer {

    fun analyzeBitmap(bmp: Bitmap): SignalResult {
        val w = bmp.width
        val h = bmp.height
        val xStart = (w * 0.02).toInt()
        val xEnd = (w * 0.98).toInt()
        val yStart = (h * 0.05).toInt()
        val yEnd = (h * 0.95).toInt()

        if (xEnd <= xStart || yEnd <= yStart) {
            return SignalResult("WAIT", 0, 0, 0, 0, "أبعاد غير صالحة", "", false, "غير محدد", "", "")
        }

        val candles = mutableListOf<OpticalCandle>()
        var inBar = false
        var barBull = true
        var barTop = yEnd
        var barBottom = yStart
        var barCols = 0

        val stepX = max(1, (xEnd - xStart) / 200)
        val stepY = max(1, (yEnd - yStart) / 200)

        // 1. المسح البصري وبناء الشموع
        for (x in xStart until xEnd step stepX) {
            var greenCount = 0
            var redCount = 0
            var colTop = yEnd
            var colBottom = yStart

            for (y in yStart until yEnd step stepY) {
                val px = bmp.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)

                val isGreen = g > r + 15 && g > b + 10 && g > 50
                val isRed = r > g + 15 && r > b + 10 && r > 50

                if (isGreen) {
                    greenCount++
                    if (y < colTop) colTop = y
                    if (y > colBottom) colBottom = y
                } else if (isRed) {
                    redCount++
                    if (y < colTop) colTop = y
                    if (y > colBottom) colBottom = y
                }
            }

            val hasCandle = (greenCount >= 3 || redCount >= 3)
            val isBullCol = greenCount >= redCount

            if (hasCandle) {
                if (!inBar || barBull != isBullCol) {
                    if (inBar && barCols >= 1 && barBottom > barTop) {
                        val high = (yEnd - barTop).toDouble()
                        val low = (yEnd - barBottom).toDouble()
                        candles.add(OpticalCandle(if (barBull) low else high, high, low, if (barBull) high else low, barBull))
                    }
                    inBar = true
                    barBull = isBullCol
                    barTop = colTop
                    barBottom = colBottom
                    barCols = 1
                } else {
                    if (colTop < barTop) barTop = colTop
                    if (colBottom > barBottom) barBottom = colBottom
                    barCols++
                }
            } else if (inBar) {
                if (barCols >= 1 && barBottom > barTop) {
                    val high = (yEnd - barTop).toDouble()
                    val low = (yEnd - barBottom).toDouble()
                    candles.add(OpticalCandle(if (barBull) low else high, high, low, if (barBull) high else low, barBull))
                }
                inBar = false
                barCols = 0
            }
        }

        if (candles.size < 5) {
            return SignalResult("WAIT", 0, candles.size, 0, 0, "شموع قليلة", "", false, "غير محدد", "", "")
        }

        val bullCount = candles.count { it.bull }
        val bearCount = candles.size - bullCount
        val closes = candles.map { it.close }
        val curPrice = closes.last()

        // 2. حساب موقع السعر (للنافذة العائمة)
        val recentCandles = candles.takeLast(15)
        val recentHigh = recentCandles.maxOf { it.high }
        val recentLow = recentCandles.minOf { it.low }
        
        var posStatus = "في المنتصف"
        val range = recentHigh - recentLow
        if (range > 0) {
            val positionPct = (curPrice - recentLow) / range
            if (positionPct > 0.8) posStatus = "قريب من المقاومة"
            else if (positionPct < 0.2) posStatus = "قريب من الدعم"
        }

        // 3. حساب المؤشرات
        val atr = candles.takeLast(14).map { it.high - it.low }.average()
        val volatility = if (curPrice > 0) (atr / curPrice) * 100 else 0.0

        val ema9 = calcEMA(closes, 9)
        val ema21 = calcEMA(closes, 21)
        val rsi = calcAdaptiveRSI(closes, volatility)
        val macd = calcMACD(closes)

        val half = candles.size / 2
        val shortTermTrend = getTrend(candles.subList(half, candles.size))
        val longTermTrend = getTrend(candles.subList(0, half))
        
        var mtfStatus = "متباين ⚠️"
        if (shortTermTrend == longTermTrend) mtfStatus = "توافق $shortTermTrend 🔥"

        // 4. نظام النقاط (التصويت)
        var bullPts = 0.0
        var bearPts = 0.0
        val bDown = mutableListOf<String>()

        if (longTermTrend == "CALL") { bullPts += 3.0; bDown.add("ترند عام:+3.0") }
        else if (longTermTrend == "PUT") { bearPts += 3.0; bDown.add("ترند عام:-3.0") }

        if (shortTermTrend == "CALL" && longTermTrend == "CALL") { bullPts += 2.0; bDown.add("MTF:+2.0") }
        else if (shortTermTrend == "PUT" && longTermTrend == "PUT") { bearPts += 2.0; bDown.add("MTF:-2.0") }

        if (ema9 != null && ema21 != null) {
            if (curPrice > ema9 && ema9 > ema21) { bullPts += 2.0; bDown.add("EMA:+2.0") }
            else if (curPrice < ema9 && ema9 < ema21) { bearPts += 2.0; bDown.add("EMA:-2.0") }
        }

        if (rsi != null) {
            val ob = if (volatility > 0.5) 75.0 else 70.0
            val os = if (volatility > 0.5) 25.0 else 30.0
            if (rsi <= os) { bullPts += 2.0; bDown.add("RSI:+2.0") }
            else if (rsi >= ob) { bearPts += 2.0; bDown.add("RSI:-2.0") }
        }

        if (macd != null) {
            if (macd.first > 0 && macd.second > 0) { bullPts += 1.5; bDown.add("MACD:+1.5") }
            else if (macd.first < 0 && macd.second < 0) { bearPts += 1.5; bDown.add("MACD:-1.5") }
        }

        val totalPts = bullPts + bearPts
        val topScore = max(bullPts, bearPts)
        val scorePct = ((topScore / 12.0) * 100).toInt().coerceIn(0, 98)
        val confidence = if (totalPts > 0) (topScore / totalPts) * 100 else 0.0
        val breakdownStr = bDown.take(3).joinToString(" | ")

        var regime = "سوق عرضي"
        if (volatility > 0.3) regime = "سوق متقلب حاد"
        else if (longTermTrend == "CALL") regime = "اتجاه صاعد"
        else if (longTermTrend == "PUT") regime = "اتجاه هابط"

        // 5. اتخاذ القرار
        if (mtfStatus.contains("متباين") || abs(bullPts - bearPts) < 2.0) {
            return SignalResult("WAIT", scorePct, candles.size, bullCount, bearCount, "تضارب الأطر/المؤشرات", breakdownStr, true, regime, mtfStatus, posStatus)
        }

        if (topScore < 7.0 || confidence < 70.0) {
            return SignalResult("WAIT", scorePct, candles.size, bullCount, bearCount, "إشارة غير مؤكدة", breakdownStr, false, regime, mtfStatus, posStatus)
        }

        val isCall = bullPts > bearPts
        return SignalResult(
            direction = if (isCall) "CALL" else "PUT",
            score = scorePct,
            candleCount = candles.size,
            bullCount = bullCount,
            bearCount = bearCount,
            reason = if (isCall) "شراء مؤكد" else "بيع مؤكد",
            breakdown = breakdownStr,
            isConflict = false,
            marketRegime = regime,
            mtfStatus = mtfStatus,
            positionStatus = posStatus
        )
    }

    private fun getTrend(candles: List<OpticalCandle>): String {
        if (candles.size < 3) return "WAIT"
        return if (candles.last().close > candles.first().close) "CALL" else "PUT"
    }

    private fun calcAdaptiveRSI(closes: List<Double>, volatility: Double): Double? {
        val period = if (volatility > 0.5) 10 else if (volatility < 0.1) 18 else 14
        if (closes.size <= period) return null
        var gains = 0.0; var losses = 0.0
        for (i in (closes.size - period) until closes.size) {
            val d = closes[i] - closes[i - 1]
            if (d >= 0) gains += d else losses -= d
        }
        if (losses == 0.0) return 100.0
        val rs = (gains / period) / (losses / period)
        return 100.0 - 100.0 / (1.0 + rs)
    }

    private fun calcEMA(values: List<Double>, period: Int): Double? {
        if (values.size < period) return null
        val k = 2.0 / (period + 1)
        var ema = values.take(period).average()
        for (i in period until values.size) { ema = values[i] * k + ema * (1.0 - k) }
        return ema
    }

    private fun calcMACD(values: List<Double>): Pair<Double, Double>? {
        if (values.size < 35) return null
        val ema12 = calcEMA(values, 12) ?: return null
        val ema26 = calcEMA(values, 26) ?: return null
        val macdLine = ema12 - ema26
        return Pair(macdLine, macdLine * 0.2)
    }
}
