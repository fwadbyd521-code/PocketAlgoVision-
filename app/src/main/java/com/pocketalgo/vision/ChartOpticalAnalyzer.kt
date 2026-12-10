package com.pocketalgo.vision

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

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
    val isConflict: Boolean
)

object ChartOpticalAnalyzer {

    fun analyzeBitmap(bmp: Bitmap): SignalResult {
        val w = bmp.width
        val h = bmp.height
        val xStart = (w * 0.05).toInt()
        val xEnd = (w * 0.85).toInt()
        val yStart = (h * 0.15).toInt()
        val yEnd = (h * 0.85).toInt()

        if (xEnd <= xStart || yEnd <= yStart) {
            return SignalResult("WAIT", 0, 0, "أبعاد غير صالحة", "", false)
        }

        val candles = mutableListOf<OpticalCandle>()
        var inBar = false
        var barBull = true
        var barTop = yEnd
        var barBottom = yStart
        var barCols = 0

        val stepX = max(1, (xEnd - xStart) / 150)
        val stepY = max(1, (yEnd - yStart) / 150)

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

                val isGreen = g > r + 20 && g > b + 10 && g > 60
                val isRed = r > g + 20 && r > b + 10 && r > 60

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

            val hasCandle = (greenCount >= 2 || redCount >= 2)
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

        if (candles.size < 15) {
            return SignalResult("WAIT", (candles.size * 4).coerceAtMost(45), candles.size, "شمعة قليلة", "", false)
        }

        val closes = candles.map { it.close }
        val curPrice = closes.last()

        var bullPts = 0.0
        var bearPts = 0.0
        val bDown = mutableListOf<String>()

        // --- 🛑 1. فلتر الاتجاه العام القاسي (Trend Filter) ---
        val ema9 = calcEMA(closes, 9)
        val ema21 = calcEMA(closes, 21)
        
        if (ema9 != null && ema21 != null) {
            if (curPrice > ema21 && ema9 > ema21) {
                bullPts += 4.0 // مكافأة قوية للترند الصاعد
                bDown.add("ترند صاعد:+4.0")
            } else if (curPrice < ema21 && ema9 < ema21) {
                bearPts += 4.0 // مكافأة قوية للترند الهابط
                bDown.add("ترند هابط:-4.0")
            } else {
                bDown.add("سوق عرضي")
            }
        }

        // --- 2. المؤشرات الفنية ---
        val rsi = calcRSI(closes, 14)
        val macd = calcMACD(closes)
        val stoch = calcStochastic(candles, 14)

        if (rsi != null) {
            if (rsi <= 25.0 && bearPts < 4.0) { bullPts += 2.0; bDown.add("RSI:+2.0") }
            else if (rsi >= 75.0 && bullPts < 4.0) { bearPts += 2.0; bDown.add("RSI:-2.0") }
            else if (rsi > 55 && bullPts >= 4.0) { bullPts += 1.0; bDown.add("RSI:+1.0") }
            else if (rsi < 45 && bearPts >= 4.0) { bearPts += 1.0; bDown.add("RSI:-1.0") }
        }

        if (macd != null) {
            if (macd.first > 0 && macd.second > 0 && bullPts >= 4.0) { bullPts += 2.0; bDown.add("MACD:+2.0") }
            else if (macd.first < 0 && macd.second < 0 && bearPts >= 4.0) { bearPts += 2.0; bDown.add("MACD:-2.0") }
        }

        if (stoch != null) {
            if (stoch < 20.0 && bearPts < 4.0) { bullPts += 1.0; bDown.add("Stoch:+1.0") }
            else if (stoch > 80.0 && bullPts < 4.0) { bearPts += 1.0; bDown.add("Stoch:-1.0") }
        }

        // --- 3. الحساب النهائي ---
        val totalPts = bullPts + bearPts
        val topScore = max(bullPts, bearPts)
        val scorePct = ((topScore / 12.0) * 100).toInt().coerceIn(0, 98)
        val confidence = if (totalPts > 0) (topScore / totalPts) * 100 else 0.0
        val breakdownStr = bDown.take(4).joinToString(" | ")

        // منع التضارب: إذا كانت النقاط متقاربة، نرفض الإشارة
        if (abs(bullPts - bearPts) < 2.0) {
            return SignalResult("WAIT", scorePct, candles.size, "تضارب قوي", breakdownStr, true)
        }

        // شروط الدخول الصارمة
        if (topScore < 6.0 || confidence < 70.0) {
            return SignalResult("WAIT", scorePct, candles.size, "تذبذب السوق", breakdownStr, false)
        }

        val isCall = bullPts > bearPts
        return SignalResult(
            direction = if (isCall) "CALL" else "PUT",
            score = scorePct,
            candleCount = candles.size,
            reason = if (isCall) "شراء قوي" else "بيع قوي",
            breakdown = breakdownStr,
            isConflict = false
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

    private fun calcStochastic(candles: List<OpticalCandle>, period: Int): Double? {
        if (candles.size < period) return null
        val slice = candles.takeLast(period)
        val highest = slice.maxOf { it.high }
        val lowest = slice.minOf { it.low }
        if (highest == lowest) return 50.0
        val cur = candles.last().close
        return ((cur - lowest) / (highest - lowest)) * 100.0
    }
}
