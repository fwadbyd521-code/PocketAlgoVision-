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
    val reason: String
)

object ChartOpticalAnalyzer {

    fun analyzeBitmap(bmp: Bitmap): SignalResult {
        val w = bmp.width
        val h = bmp.height
        val xStart = (w * 0.08).toInt()
        val xEnd = (w * 0.82).toInt()
        val yStart = (h * 0.16).toInt()
        val yEnd = (h * 0.78).toInt()

        if (xEnd <= xStart || yEnd <= yStart) {
            return SignalResult("WAIT", 0, 0, "أبعاد الشاشة غير صالحة")
        }

        val candles = mutableListOf<OpticalCandle>()
        var inBar = false
        var barBull = true
        var barTop = yEnd
        var barBottom = yStart
        var barCols = 0

        val stepX = max(1, (xEnd - xStart) / 140)
        val stepY = max(1, (yEnd - yStart) / 140)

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

                val isGreen = g > r + 24 && g > b + 15 && g > 70
                val isRed = r > g + 24 && r > b + 15 && r > 70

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

        if (candles.size < 10) {
            return SignalResult(
                "WAIT",
                (candles.size * 5).coerceAtMost(45),
                candles.size,
                "تم رصد ${candles.size} شمعة - افتح شارت الشموع"
            )
        }

        val closes = candles.map { it.close }
        val last = candles.last()
        val prev = candles[candles.size - 2]

        val ema5 = calcEMA(closes, 5)
        val ema13 = calcEMA(closes, 13)
        val rsi = calcRSI(closes, 7)
        val bb = calcBollinger(closes, min(14, closes.size))

        var bullPts = 0
        var bearPts = 0
        val bullTags = mutableListOf<String>()
        val bearTags = mutableListOf<String>()

        if (ema5 != null && ema13 != null) {
            if (ema5 > ema13 && last.close >= ema5) {
                bullPts += 28; bullTags.add("EMA↑")
            } else if (ema5 < ema13 && last.close <= ema5) {
                bearPts += 28; bearTags.add("EMA↓")
            }
        }

        if (rsi != null) {
            when {
                rsi <= 28.0 -> { bullPts += 25; bearPts -= 15; bullTags.add("RSI ${rsi.toInt()}") }
                rsi >= 72.0 -> { bearPts += 25; bullPts -= 15; bearTags.add("RSI ${rsi.toInt()}") }
                rsi >= 53.0 -> { bullPts += 16; bullTags.add("RSI ${rsi.toInt()}") }
                rsi <= 47.0 -> { bearPts += 16; bearTags.add("RSI ${rsi.toInt()}") }
            }
        }

        if (bb != null) {
            if (last.close <= bb.first) {
                bullPts += 22; bullTags.add("BB دعم")
            } else if (last.close >= bb.second) {
                bearPts += 22; bearTags.add("BB مقاومة")
            }
        }

        if (last.bull && prev.bull) {
            bullPts += 18; bullTags.add("زخم↑")
        } else if (!last.bull && !prev.bull) {
            bearPts += 18; bearTags.add("زخم↓")
        }

        val bullScore = bullPts.coerceIn(0, 98)
        val bearScore = bearPts.coerceIn(0, 98)
        val topScore = max(bullScore, bearScore)
        val spread = abs(bullScore - bearScore)

        if (topScore < 68 || spread < 15) {
            return SignalResult("WAIT", topScore, candles.size, "تذبذب ($topScore%) • ${candles.size} شمعة")
        }

        val isCall = bullScore > bearScore
        val tags = if (isCall) bullTags else bearTags
        return SignalResult(
            direction = if (isCall) "CALL" else "PUT",
            score = topScore,
            candleCount = candles.size,
            reason = tags.take(3).joinToString(" • ")
        )
    }

    private fun calcEMA(values: List<Double>, period: Int): Double? {
        if (values.size < period) return null
        val k = 2.0 / (period + 1)
        var ema = values.take(period).average()
        for (i in period until values.size) {
            ema = values[i] * k + ema * (1.0 - k)
        }
        return ema
    }

    private fun calcRSI(closes: List<Double>, period: Int): Double? {
        if (closes.size <= period) return null
        var gains = 0.0
        var losses = 0.0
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
}
