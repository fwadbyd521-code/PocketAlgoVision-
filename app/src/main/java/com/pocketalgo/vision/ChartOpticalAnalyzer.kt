package com.pocketalgo.vision

import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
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
            return SignalResult("WAIT", 0, 0, "أبعاد الشاشة غير صالحة", "", false)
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
                        candles.add(
                            OpticalCandle(
                                open = if (barBull) low else high,
                                high = high,
                                low = low,
                                close = if (barBull) high else low,
                                bull = barBull
                            )
                        )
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
                    candles.add(
                        OpticalCandle(
                            open = if (barBull) low else high,
                            high = high,
                            low = low,
                            close = if (barBull) high else low,
                            bull = barBull
                        )
                    )
                }
                inBar = false
                barCols = 0
            }
        }

        if (candles.size < 15) {
            return SignalResult("WAIT", (candles.size * 4).coerceAtMost(45), candles.size, "تم رصد ${candles.size} شمعة - اقترب أكثر", "", false)
        }

        val closes = candles.map { it.close }
        val curPrice = closes.last()

        val ema9 = calcEMA(closes, 9)
        val ema21 = calcEMA(closes, 21)
        val rsi = calcRSI(closes, 14)
        val bb = calcBollinger(closes, 20)
        val macd = calcMACD(closes)
        val stoch = calcStochastic(candles, 14)
        val pattern = detectPattern(candles)

        var bullPts = 0.0
        var bearPts = 0.0
        val bDown = mutableListOf<String>()

        if (ema9 != null && ema21 != null) {
            if (curPrice > ema9 && ema9 > ema21) { bullPts += 2.5; bDown.add("EMA:+2.5") }
            else if (curPrice < ema9 && ema9 < ema21) { bearPts += 2.5; bDown.add("EMA:-2.5") }
        }

        if (rsi != null) {
            if (rsi <= 30.0) { bullPts += 2.4; bDown.add("RSI:+2.4") }
            else if (rsi >= 70.0) { bearPts += 2.4; bDown.add("RSI:-2.4") }
            else if (rsi > 53) { bullPts += 1.0; bDown.add("RSI:+1.0") }
            else if (rsi < 47) { bearPts += 1.0; bDown.add("RSI:-1.0") }
        }

        if (macd != null) {
            if (macd.first > 0 && macd.second > 0) { bullPts += 2.0; bDown.add("MACD:+2.0") }
            else if (macd.first < 0 && macd.second < 0) { bearPts += 2.0; bDown.add("MACD:-2.0") }
        }

        if (bb != null) {
            if (curPrice <= bb.first) { bullPts += 1.8; bDown.add("BB:+1.8") }
            else if (curPrice >= bb.second) { bearPts += 1.8; bDown.add("BB:-1.8") }
        }

        if (stoch != null) {
            if (stoch < 20.0) { bullPts += 1.6; bDown.add("Stoch:+1.6") }
            else if (stoch > 80.0) { bearPts += 1.6; bDown.add("Stoch:-1.6") }
        }

        if (pattern.direction == "CALL") { bullPts += pattern.weight; bDown.add("${pattern.label}:+${pattern.weight}") }
        else if (pattern.direction == "PUT") { bearPts += pattern.weight; bDown.add("${pattern.label}:-${pattern.weight}") }

        val totalPts = bullPts + bearPts
        val isConflict = (bullPts > 1.5 && bearPts > 1.5)
        val topScore = max(bullPts, bearPts)
        val scorePct = ((topScore / 12.3) * 100).toInt().coerceIn(0, 98)
        val confidence = if (totalPts > 0) (topScore / totalPts) * 100 else 0.0
        val breakdownStr = bDown.take(4).joinToString(" | ")

        if (isConflict) {
            return SignalResult("WAIT", scorePct, candles.size, "تضارب قوي - تم رفض الإشارة", breakdownStr, true)
        }
        
        if (topScore < 4.5 || confidence < 65.0) {
            return SignalResult("WAIT", scorePct, candles.size, "تذبذب السوق (${scorePct}%)", breakdownStr, false)
        }

        val isCall = bullPts > bearPts
        return SignalResult(
            direction = if (isCall) "CALL" else "PUT",
            score = scorePct,
            candleCount = candles.size,
            reason = if (isCall) "توافق صاعد قوي" else "توافق هابط قوي",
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

    private fun calcBollinger(closes: List<Double>, period: Int): Pair<Double, Double>? {
        if (closes.size < 8) return null
        val slice = closes.takeLast(period)
        val mean = slice.average()
        val variance = slice.map { (it - mean).pow(2) }.average()
        val std = sqrt(variance)
        return Pair(mean - 2.0 * std, mean + 2.0 * std)
    }

    private fun calcMACD(values: List<Double>): Pair<Double, Double>? {
        if (values.size < 35) return null
        val ema12 = calcEMA(values, 12) ?: return null
        val ema26 = calcEMA(values, 26) ?: return null
        val macdLine = ema12 - ema26
        val signalLine = macdLine * 0.8 
        return Pair(macdLine, macdLine - signalLine)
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

    private fun detectPattern(candles: List<OpticalCandle>): PatternResult {
        if (candles.size < 3) return PatternResult("-", "WAIT", 0.0)
        val cur = candles[candles.size - 1]
        val prev = candles[candles.size - 2]
        
        val bodyCur = abs(cur.close - cur.open)
        val bodyPrev = abs(prev.close - prev.open)
        val lowerWick = min(cur.open, cur.close) - cur.low
        val upperWick = cur.high - max(cur.open, cur.close)

        if (!prev.bull && cur.bull && cur.close > prev.open && bodyCur > bodyPrev) {
            return PatternResult("ابتلاع صاعد", "CALL", 2.5)
        }
        if (prev.bull && !cur.bull && cur.close < prev.open && bodyCur > bodyPrev) {
            return PatternResult("ابتلاع هابط", "PUT", 2.5)
        }
        if (cur.bull && lowerWick > bodyCur * 2.0 && upperWick < bodyCur * 0.5) {
            return PatternResult("مطرقة", "CALL", 2.2)
        }
        if (!cur.bull && upperWick > bodyCur * 2.0 && lowerWick < bodyCur * 0.5) {
            return PatternResult("شهاب", "PUT", 2.2)
        }

        return PatternResult("-", "WAIT", 0.0)
    }

    data class PatternResult(val label: String, val direction: String, val weight: Double)
}
