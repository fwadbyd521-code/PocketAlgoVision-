package com.pocketalgo.vision

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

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
    val reason: String,
    val breakdown: String,
    val isConflict: Boolean,
    val marketRegime: String,
    val squeezeAlert: String
)

object ChartOpticalAnalyzer {

    fun analyzeBitmap(bmp: Bitmap): SignalResult {
        val w = bmp.width
        val h = bmp.height
        // توسيع نطاق المسح ليشمل الشاشة بالكامل تقريباً
        val xStart = (w * 0.02).toInt()
        val xEnd = (w * 0.98).toInt()
        val yStart = (h * 0.05).toInt()
        val yEnd = (h * 0.95).toInt()

        if (xEnd <= xStart || yEnd <= yStart) {
            return SignalResult("WAIT", 0, 0, "أبعاد غير صالحة", "", false, "غير محدد", "")
        }

        val candles = mutableListOf<OpticalCandle>()
        var inBar = false
        var barBull = true
        var barTop = yEnd
        var barBottom = yStart
        var barCols = 0

        // دقة مسح أعلى لاكتشاف الشموع الصغيرة
        val stepX = max(1, (xEnd - xStart) / 200) 
        val stepY = max(1, (yEnd - yStart) / 200)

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

                // حساسية عالية لالتقاط الشموع الباهتة وتجاهل الخطوط الرمادية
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

            // يجب أن يكون هناك على الأقل 3 بكسلات ملونة لاعتبارها شمعة (لتجاهل المؤشرات)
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

        if (candles.size < 10) {
            return SignalResult("WAIT", 0, candles.size, "لم يتم اكتشاف شموع كافية", "", false, "غير محدد", "")
        }

        val closes = candles.map { it.close }
        val curPrice = closes.last()

        var bullPts = 0.0
        var bearPts = 0.0
        val bDown = mutableListOf<String>()

        // --- 1. فلتر الترند ونظام السوق (Trend & Regime) ---
        val half = candles.size / 2
        val firstHalfAvg = candles.take(half).map { it.close }.average()
        val secondHalfAvg = candles.takeLast(half).map { it.close }.average()
        
        val isUptrend = secondHalfAvg > firstHalfAvg * 1.0005
        val isDowntrend = secondHalfAvg < firstHalfAvg * 0.9995
        
        var marketRegime = "سوق عرضي"
        if (isUptrend) {
            bullPts += 5.0
            bDown.add("ترند صاعد:+5.0")
            marketRegime = "اتجاه صاعد قوي"
        } else if (isDowntrend) {
            bearPts += 5.0
            bDown.add("ترند هابط:-5.0")
            marketRegime = "اتجاه هابط قوي"
        }

        // --- 2. المؤشرات ---
        val ema9 = calcEMA(closes, 9)
        val ema21 = calcEMA(closes, 21)
        val rsi = calcRSI(closes, 14)
        val macd = calcMACD(closes)

        if (ema9 != null && ema21 != null) {
            if (curPrice > ema9 && ema9 > ema21 && isUptrend) { bullPts += 2.0; bDown.add("EMA:+2.0") }
            else if (curPrice < ema9 && ema9 < ema21 && isDowntrend) { bearPts += 2.0; bDown.add("EMA:-2.0") }
        }

        if (rsi != null) {
            if (rsi > 70.0 && isDowntrend) { bearPts += 2.0; bDown.add("RSI:-2.0") }
            else if (rsi < 30.0 && isUptrend) { bullPts += 2.0; bDown.add("RSI:+2.0") }
        }

        if (macd != null) {
            if (macd.first > 0 && macd.second > 0 && isUptrend) { bullPts += 1.5; bDown.add("MACD:+1.5") }
            else if (macd.first < 0 && macd.second < 0 && isDowntrend) { bearPts += 1.5; bDown.add("MACD:-1.5") }
        }

        // --- 3. بولينجر باند (Bollinger Squeeze) ---
        var squeezeAlert = ""
        if (closes.size >= 20) {
            val bb = calcBollinger(closes, 20)
            if (bb != null) {
                val bandwidth = (bb.second - bb.first) / bb.third * 100
                if (bandwidth < 0.05) {
                    squeezeAlert = "⚠️ انفجار بولينجر (Squeeze)!"
                    marketRegime = "ترقب انفجار سعري"
                }
            }
        }

        val totalPts = bullPts + bearPts
        val topScore = max(bullPts, bearPts)
        val scorePct = ((topScore / 12.0) * 100).toInt().coerceIn(0, 98)
        val confidence = if (totalPts > 0) (topScore / totalPts) * 100 else 0.0
        val breakdownStr = bDown.take(3).joinToString(" | ")

        if ((bullPts > 2.0 && bearPts > 2.0) || (!isUptrend && !isDowntrend)) {
            return SignalResult("WAIT", scorePct, candles.size, "تضارب / سوق عرضي", breakdownStr, true, marketRegime, squeezeAlert)
        }

        if (topScore < 8.0 || confidence < 75.0) {
            return SignalResult("WAIT", scorePct, candles.size, "إشارة غير مؤكدة", breakdownStr, false, marketRegime, squeezeAlert)
        }

        val isCall = bullPts > bearPts
        return SignalResult(
            direction = if (isCall) "CALL" else "PUT",
            score = scorePct,
            candleCount = candles.size,
            reason = if (isCall) "شراء مؤكد" else "بيع مؤكد",
            breakdown = breakdownStr,
            isConflict = false,
            marketRegime = marketRegime,
            squeezeAlert = squeezeAlert
        )
    }

    private fun calcEMA(values: List<Double>, period: Int): Double? {
        if (values.size < period) return null
        val k = 2.0 / (period + 1)
        var ema = values.take(period).average()
        for (i in period until values.size) { ema = values[i] * k + ema * (1.0 - k) }
        return ema
    }

    private fun calcRSI(closes: List<Double>, period: Int): Double? {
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

    private fun calcMACD(values: List<Double>): Pair<Double, Double>? {
        if (values.size < 35) return null
        val ema12 = calcEMA(values, 12) ?: return null
        val ema26 = calcEMA(values, 26) ?: return null
        val macdLine = ema12 - ema26
        return Pair(macdLine, macdLine * 0.2)
    }

    private fun calcBollinger(closes: List<Double>, period: Int): Triple<Double, Double, Double>? {
        if (closes.size < period) return null
        val slice = closes.takeLast(period)
        val mean = slice.average()
        val variance = slice.map { (it - mean) * (it - mean) }.average()
        val std = sqrt(variance)
        return Triple(mean - 2.0 * std, mean + 2.0 * std, mean)
    }
}
