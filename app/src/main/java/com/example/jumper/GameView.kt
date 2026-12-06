package com.example.jumper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import kotlin.random.Random

class GameView(context: Context) : View(context) {

    var onScore: ((Int) -> Unit)? = null
    var onGameOver: ((Int) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ui = Handler(Looper.getMainLooper())
    private val rnd = Random(System.currentTimeMillis())

    // размеры, считаются при первом onSizeChanged
    private var w = 0f
    private var h = 0f

    // герой
    private var heroX = 0f
    private var heroY = 0f
    private var heroVy = 0f
    private var heroW = 0f
    private var heroH = 0f
    private val gravity = 2200f
    private val jumpPower = 900f
    private val moveSpeed = 520f        // боковая скорость
    private var heroVx = 0f
    private var touchZone = 0
    private var continues = 0           // сколько продолжений уже куплено
    private val continueCost = 25       // цена продолжения в монетах
    private val chestCooldownMs = 60L * 60L * 1000L   // раз в час
    private var lastChestMs = 0L        // когда открывали сундук
    private var chestOpen = false       // открыт сейчас
    private var chestPrize = 0          // сколько выпало
    private var chestResultMs = 0L      // сколько показывать результат
    private val prefs by lazy {
        context.getSharedPreferences("jumper_save", Context.MODE_PRIVATE)
    }

    // камера и платформы
    private var camY = 0f
    private var topScore = 0f
    private var platforms = mutableListOf<Plat>()
    private var collected = 0
    private var level = 1                 // текущий уровень
    private var bestMeters = 0            // лучший результат в метрах (на экране уровней)
    private var metersNow = 0             // сколько пройдено в текущей попытке
    private var levelFromMeters = 0       // метры, пройденные в этом уровне (с нуля)
    private var showLevels = false        // открыт список уровней

    // цели уровней в метрах
    private val levelGoals = intArrayOf(
        1000, 2500, 4000, 6000, 7500, 9000, 10200,
        12000, 14500, 17000, 20000, 24500, 27000, 30000
    )

    private var running = false
    private var dead = false
    private var lastTick = 0L
    private var timeMs = 0L

    private class Plat(
        val x: Float,
        var y: Float,
        val width: Float,
        var coin: Boolean,
        val fading: Boolean = false,     // исчезающая
        var fade: Float = 1f,            // 1 = целая, 0 = исчезла
        var touched: Boolean = false     // по ней уже прыгали
    )

    private val ticker = object : Runnable {
        override fun run() {
            if (running) step()
            ui.postDelayed(this, 16L)
        }
    }

    init {
        isFocusable = true
        lastChestMs = prefs.getLong("lastChestMs", 0L)
        bestMeters = prefs.getInt("bestMeters", 0)
        levelFromMeters = prefs.getInt("levelFromMeters", 0)
        level = prefs.getInt("level", 1).coerceIn(1, levelGoals.size)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ui.post(ticker)
    }

    override fun onDetachedFromWindow() {
        ui.removeCallbacks(ticker)
        super.onDetachedFromWindow()
    }

    fun restart() {
        if (w > 0f) reset()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        this.w = w.toFloat()
        this.h = h.toFloat()
        if (platforms.isEmpty()) reset()
    }

    private fun reset() {
        // лучший результат в рамках текущего уровня
        if (metersNow > bestMeters) {
            bestMeters = metersNow
            prefs.edit().putInt("bestMeters", bestMeters).apply()
        }
        // если цель уровня достигнута — поднимаем уровень и начинаем заново с нуля
        if (checkLevelUp()) {
            levelFromMeters = 0
            bestMeters = 0
            prefs.edit().putInt("bestMeters", 0).putInt("levelFromMeters", 0).apply()
        }
        dead = false
        collected = 0
        continues = 0
        camY = 0f
        topScore = 0f
        timeMs = 0L
        lastTick = System.nanoTime()

        heroW = w * 0.10f
        heroH = heroW
        heroX = w * 0.5f - heroW / 2f
        heroY = h * 0.72f
        heroVy = 0f
        heroVx = 0f
        touchZone = 0

        platforms.clear()
        // стартовая платформа под героем
        platforms.add(Plat(w * 0.5f - w * 0.18f, heroY + heroH, w * 0.36f, false))
        var y = heroY + heroH - h * 0.16f
        while (y > -h * 0.4f) {
            addPlatformAt(y)
            y -= h * 0.16f
        }
        running = true
        onScore?.invoke(0)
        invalidate()
    }

    private fun addPlatformAt(y: Float) {
        val pw = w * (0.20f + rnd.nextFloat() * 0.16f)
        val px = rnd.nextFloat() * (w - pw)
        val coin = rnd.nextInt(100) < 55
        val fading = rnd.nextInt(100) < 35
        platforms.add(Plat(px, y, pw, coin, fading))
    }

    private fun step() {
        val now = System.nanoTime()
        val dt = ((now - lastTick) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastTick = now
        timeMs += (dt * 1000).toLong()

        if (dead) {
            invalidate()
            return
        }

        // физика
        heroVy += gravity * dt
        heroY += heroVy * dt

        // движение вбок
        if (heroVx != 0f) {
            heroX += heroVx * moveSpeed * dt
            if (heroX < 0f) heroX = 0f
            if (heroX > w - heroW) heroX = w - heroW
        }

        // столкновение сверху с платформами
        if (heroVy > 0f) {
            for (p in platforms) {
                val feet = heroY + heroH
                val withinX = heroX + heroW > p.x + 4f && heroX < p.x + p.width - 4f
                if (p.fading && p.fade <= 0f) continue      // провалилась
                if (withinX && feet >= p.y && feet <= p.y + 26f) {
                    heroY = p.y - heroH
                    heroVy = -jumpPower
                    if (p.fading) p.touched = true
                    if (p.coin) {
                        p.coin = false
                        collected++
                        onScore?.invoke(collected)
                    }
                }
            }
        }

        // исчезающие платформы тают после того, как по ним прыгнули
        // исчезающие платформы тают и полностью удаляются из мира
        platforms.removeAll { p ->
            if (p.fading && p.fade > 0f) p.fade -= dt * 1.6f
            p.fading && p.fade <= 0f
        }

        // камера — когда герой выше середины
        // дошли до цели уровня прямо в игре — новый уровень с нуля
        levelFromMeters = (topScore / 10f).toInt()
        if (levelFromMeters >= curGoal() && level < levelGoals.size) {
            level++
            levelFromMeters = 0
            bestMeters = 0
            prefs.edit().putInt("level", level)
                .putInt("levelFromMeters", 0)
                .putInt("bestMeters", 0).apply()
            reset()
            return
        }

        val mid = h * 0.45f
        if (heroY < mid) {
            val shift = mid - heroY
            heroY = mid
            camY += shift
            topScore += shift
            for (p in platforms) p.y += shift
            platforms.removeAll { it.y > h + 120f }
            var topY: Float = (platforms.minOfOrNull { it.y } ?: h) - h * 0.16f
            while (topY > -h * 0.4f) {
                addPlatformAt(topY)
                topY = topY - h * 0.16f
            }
        }

        // падение
        if (heroY > h + heroH * 2f) {
            dead = true
            running = true
            onGameOver?.invoke(collected)
        }

        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (dead) {
                    // экран смерти: кнопка продолжения слева, заново — справа
                    val btnTop = h * 0.62f
                    val btnBottom = h * 0.72f
                    if (event.y in btnTop..btnBottom && event.x < w / 2f) {
                        tryContinue()
                    } else if (event.y in btnTop..btnBottom && event.x >= w / 2f) {
                        reset()
                    } else if (collected >= continueCost()) {
                        tryContinue()
                    } else {
                        reset()
                    }
                    return true
                }
                // значок списка уровней — правый верхний угол
                if (event.y < h * 0.115f && event.x > w * 0.80f) {
                    showLevels = !showLevels
                    invalidate()
                    return true
                }
                // если открыт список — тап где угодно его закрывает
                if (showLevels) {
                    showLevels = false
                    invalidate()
                    return true
                }
                // сундук в правом нижнем углу — если готов
                if (chestReady() && event.y > h * 0.82f && event.x > w * 0.72f) {
                    openChest()
                    return true
                }
                val third = w / 3f
                touchZone = when {
                    event.x < third -> -1
                    event.x > third * 2f -> 1
                    else -> 2
                }
                if (touchZone == 2) {
                    if (heroVy > 0f) heroVy = -jumpPower * 0.72f
                    heroVx = 0f
                } else {
                    heroVx = touchZone.toFloat()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                heroVx = 0f
                touchZone = 0
            }
        }
        return true
    }

    // стоимость следующего продолжения: 25, потом 50, 75…
    private fun continueCost(): Int = continueCost * (continues + 1)

    // текущая цель в метрах
    private fun curGoal(): Int = levelGoals[(level - 1).coerceIn(0, levelGoals.size - 1)]

    // пройдено ли к цели: поднимаем уровень, если да
    // возвращает true, если уровень вырос
    private fun checkLevelUp(): Boolean {
        var up = false
        while (level < levelGoals.size && bestMeters >= curGoal()) {
            level++
            prefs.edit().putInt("level", level).apply()
            up = true
        }
        return up
    }

    // прогресс к цели 0..1
    private fun levelProgress(): Float {
        val goal = curGoal().toFloat()
        if (goal <= 0f) return 0f
        // каждый уровень считается с нуля метров
        return (levelFromMeters.toFloat() / goal).coerceIn(0f, 1f)
    }

    // сколько осталось до сундука
    private fun chestWaitMs(): Long {
        val left = chestCooldownMs - (System.currentTimeMillis() - lastChestMs)
        return if (left > 0L) left else 0L
    }

    private fun chestReady(): Boolean = chestWaitMs() == 0L

    // честное распределение: снизу вверх, от самого редкого
    private fun openChest() {
        if (!chestReady()) return
        val roll = rnd.nextInt(1000)
        val prize = when {
            roll < 50 -> 200        // 5%
            roll < 150 -> 150       // 10%
            roll < 350 -> 120       // 20%
            roll < 750 -> 80        // 40%
            roll < 950 -> 50        // 60% шанс на «50 и выше» → берём 50
            else -> 10              // остаток
        }
        collected += prize
        chestPrize = prize
        chestOpen = true
        chestResultMs = System.currentTimeMillis()
        lastChestMs = System.currentTimeMillis()
        prefs.edit().putLong("lastChestMs", lastChestMs).apply()
        onScore?.invoke(collected)
        invalidate()
    }

    // купить продолжение за монеты
    private fun tryContinue() {
        val cost = continueCost()
        if (collected < cost) return
        collected -= cost
        continues++
        dead = false
        heroVx = 0f
        touchZone = 0
        heroVy = -jumpPower * 0.6f
        // поднимаем героя туда, где есть платформа под ногами
        heroY = h * 0.45f
        // достраиваем платформу прямо под ним, чтобы продолжение было честным
        platforms.add(Plat(heroX.coerceIn(0f, w - w * 0.28f), heroY + heroH + 6f, w * 0.28f, false))
        onScore?.invoke(collected)
        invalidate()
    }

    private fun drawLevelsButton(c: Canvas, w: Float, h: Float) {
        val cx = w * 0.90f
        val cy = w * 0.075f
        paint.style = Paint.Style.FILL
        paint.color = 0xAA000000.toInt()
        c.drawCircle(cx, cy, w * 0.055f, paint)
        paint.color = Color.WHITE
        paint.textSize = w * 0.048f
        paint.textAlign = Paint.Align.CENTER
        c.drawText("≡", cx, cy + w * 0.017f, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun drawLevelsList(c: Canvas, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        paint.color = 0xF2101824.toInt()
        c.drawRect(0f, 0f, w, h, paint)

        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = w * 0.075f
        c.drawText("Уровни", w / 2f, h * 0.09f, paint)

        val top = h * 0.14f
        val rowH = (h * 0.82f) / levelGoals.size
        paint.textSize = Math.min(w * 0.042f, rowH * 0.62f)

        for (i in levelGoals.indices) {
            val y = top + rowH * i + rowH * 0.7f
            val isCur = (i + 1) == level
            val passed = (i + 1) < level
            val goal = levelGoals[i]

            // номер и цель
            paint.textAlign = Paint.Align.LEFT
            paint.color = when {
                isCur -> 0xFFFFD277.toInt()
                passed -> 0xFF69F0AE.toInt()
                else -> 0x88FFFFFF.toInt()
            }
            c.drawText("${i + 1} уровень", w * 0.06f, y, paint)

            // метры
            paint.textAlign = Paint.Align.RIGHT
            c.drawText("$goal м", w * 0.94f, y, paint)

            // маленькая полоса прогресса для текущего
            if (isCur) {
                val bx = w * 0.06f
                val bw = w * 0.88f
                val by = y + rowH * 0.12f
                val bh = rowH * 0.16f
                paint.color = 0x33FFFFFF
                c.drawRoundRect(RectF(bx, by, bx + bw, by + bh), bh / 2f, bh / 2f, paint)
                val p = levelProgress()
                if (p > 0.01f) {
                    paint.shader = LinearGradient(
                        bx, 0f, bx + bw * p, 0f,
                        intArrayOf(0xFFFF1744.toInt(), 0xFF43A047.toInt()),
                        null, Shader.TileMode.CLAMP
                    )
                    c.drawRoundRect(RectF(bx, by, bx + bw * p, by + bh), bh / 2f, bh / 2f, paint)
                    paint.shader = null
                }
            }
        }

        paint.textAlign = Paint.Align.CENTER
        paint.color = 0xAAFFFFFF.toInt()
        paint.textSize = w * 0.038f
        c.drawText("Лучший результат: $bestMeters м", w / 2f, h * 0.975f, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun drawChest(c: Canvas, w: Float, h: Float) {
        val now = System.currentTimeMillis()
        // результат показываем 2,5 секунды
        if (chestOpen && now - chestResultMs > 2500L) chestOpen = false

        val ready = chestReady()
        val cx = w * 0.86f
        val cy = h * 0.90f
        val r = w * 0.075f

        // кнопка-сундук
        paint.style = Paint.Style.FILL
        paint.color = if (ready) 0xFFFFB300.toInt() else 0x55FFFFFF
        c.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = if (ready) 0xFFFFF3C4.toInt() else 0x44FFFFFF
        c.drawCircle(cx, cy, r, paint)
        paint.style = Paint.Style.FILL

        // крышка и корпус сундука
        paint.color = if (ready) 0xFF8D6E63.toInt() else 0x888D6E63.toInt()
        c.drawRoundRect(RectF(cx - r * 0.6f, cy - r * 0.35f, cx + r * 0.6f, cy + r * 0.45f), 4f, 4f, paint)
        paint.color = if (ready) 0xFFFFD277.toInt() else 0x88FFD277.toInt()
        c.drawRect(cx - 3f, cy - r * 0.1f, cx + 3f, cy + r * 0.18f, paint)

        if (ready) {
            // мягкое свечение
            val pulse = (0.5f + 0.5f * kotlin.math.sin(now / 400.0).toFloat())
            paint.color = ((60 * pulse).toInt() shl 24) or 0xFFFFD277.toInt()
            c.drawCircle(cx, cy, r * 1.35f, paint)
        } else {
            // сколько ждать
            val left = chestWaitMs()
            val mins = (left / 60000L).toInt() + 1
            paint.color = Color.WHITE
            paint.textSize = w * 0.032f
            paint.textAlign = Paint.Align.CENTER
            c.drawText("${mins}м", cx, cy + r * 1.5f, paint)
            paint.textAlign = Paint.Align.LEFT
        }

        // выпавший приз всплывает в центре
        if (chestOpen) {
            val t = ((now - chestResultMs) / 2500f).coerceIn(0f, 1f)
            val alpha = ((1f - t * t) * 255).toInt().coerceIn(0, 255)
            paint.color = (alpha shl 24) or 0xFFFFD277.toInt()
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = w * 0.11f
            c.drawText("+$chestPrize", w / 2f, h * (0.30f - 0.06f * t), paint)
            paint.textSize = w * 0.045f
            paint.color = (alpha shl 24) or 0xFFFFFFFF.toInt()
            c.drawText("из сундука", w / 2f, h * (0.36f - 0.06f * t), paint)
            paint.textAlign = Paint.Align.LEFT
        }
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        if (w <= 0f) return

        paint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFF0B1020.toInt(), 0xFF1B2A4A.toInt(), 0xFF2E4A72.toInt()),
            floatArrayOf(0f, 0.6f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, paint)
        paint.shader = null

        // звёзды
        paint.color = 0x66FFFFFF
        for (i in 0 until 24) {
            val sx = ((i * 137) % 100) / 100f * w
            val sy = (((i * 211) % 1000) / 1000f * h + camY * 0.15f) % h
            c.drawCircle(sx, sy, 2.2f, paint)
        }

        // платформы
        for (p in platforms) {
            if (p.fading && p.fade <= 0f) continue          // уже исчезла
            val alpha = if (p.fading) p.fade.coerceIn(0f, 1f) else 1f
            if (p.fading) {
                val a = (255 * alpha).toInt().coerceIn(0, 255)
                paint.color = (a shl 24) or 0xFFFF8A65.toInt()
            } else {
                paint.color = 0xFF4FC3F7.toInt()
            }
            c.drawRoundRect(RectF(p.x, p.y, p.x + p.width, p.y + 18f), 9f, 9f, paint)
            // тень гаснет вместе с платформой
            paint.color = ((0x33 * alpha).toInt().coerceIn(0, 255) shl 24)
            c.drawRoundRect(RectF(p.x, p.y + 13f, p.x + p.width, p.y + 18f), 6f, 6f, paint)
            if (p.coin) {
                val cx = p.x + p.width / 2f
                val cy = p.y - 18f
                val ca = (255 * alpha).toInt().coerceIn(0, 255)
                paint.color = (ca shl 24) or 0xFFFFD277.toInt()
                c.drawCircle(cx, cy, 9f, paint)
                paint.color = (ca shl 24) or 0xFFFFF3C4.toInt()
                c.drawCircle(cx - 3f, cy - 3f, 3.2f, paint)
            }
        }

        // герой
        paint.color = 0xFFFF7043.toInt()
        c.drawRoundRect(
            RectF(heroX, heroY, heroX + heroW, heroY + heroH),
            heroW * 0.25f, heroW * 0.25f, paint
        )
        paint.color = 0xFFFFFFFF.toInt()
        val eye = heroW * 0.16f
        c.drawCircle(heroX + heroW * 0.35f, heroY + heroH * 0.36f, eye, paint)
        c.drawCircle(heroX + heroW * 0.65f, heroY + heroH * 0.36f, eye, paint)

        // подсказка зон
        paint.color = 0x22FFFFFF
        c.drawRect(0f, 0f, w / 3f, h, paint)
        c.drawRect(w * 2f / 3f, 0f, w, h, paint)
        paint.color = 0x66FFFFFF
        paint.textSize = w * 0.07f
        paint.textAlign = Paint.Align.CENTER
        c.drawText("<", w / 6f, h * 0.93f, paint)
        c.drawText(">", w * 5f / 6f, h * 0.93f, paint)
        c.drawText("^", w / 2f, h * 0.93f, paint)
        paint.textAlign = Paint.Align.LEFT

        // сундук
        drawChest(c, w, h)
        drawLevelsButton(c, w, h)
        if (showLevels && !dead) drawLevelsList(c, w, h)

        // ── верхняя панель ──────────────────────────────
        // строка 1: уровень крупно слева, высота справа
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.LEFT
        paint.textSize = w * 0.085f
        c.drawText("$level уровень", w * 0.045f, h * 0.075f, paint)

        val height = (topScore / 10f).toInt()
        metersNow = height
        paint.textAlign = Paint.Align.RIGHT
        paint.textSize = w * 0.045f
        c.drawText("Высота: $height м", w - w * 0.13f, h * 0.062f, paint)
        paint.textAlign = Paint.Align.LEFT

        // строка 2: полоса прохождения
        val barLeft = w * 0.045f
        val barRight = w - w * 0.045f
        val barY = h * 0.095f
        val barH = w * 0.024f
        paint.color = 0x44FFFFFF
        c.drawRoundRect(RectF(barLeft, barY, barRight, barY + barH), barH / 2f, barH / 2f, paint)

        val prog = levelProgress()
        val fillRight = barLeft + (barRight - barLeft) * prog
        if (prog > 0.02f) {
            paint.shader = LinearGradient(
                barLeft, 0f, fillRight, 0f,
                intArrayOf(0xFFFF1744.toInt(), 0xFFFF8A65.toInt(), 0xFF43A047.toInt()),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRoundRect(RectF(barLeft, barY, fillRight, barY + barH), barH / 2f, barH / 2f, paint)
            paint.shader = null
            paint.color = 0xFF69F0AE.toInt()
            c.drawCircle(fillRight, barY + barH / 2f, barH * 0.8f, paint)
        }

        // строка 3: цель и монеты — одна строка, не наезжают друг на друга
        paint.color = 0xCCFFFFFF.toInt()
        paint.textSize = w * 0.038f
        paint.textAlign = Paint.Align.LEFT
        c.drawText("${levelFromMeters} / ${curGoal()} м", barLeft, barY + barH + w * 0.052f, paint)

        paint.textAlign = Paint.Align.RIGHT
        c.drawText("Монеты: $collected", w - w * 0.045f, barY + barH + w * 0.052f, paint)
        paint.textAlign = Paint.Align.LEFT

        // подсказка зон
        paint.color = 0x22FFFFFF
        c.drawRect(0f, 0f, w / 3f, h, paint)
        c.drawRect(w * 2f / 3f, 0f, w, h, paint)
        paint.color = 0x66FFFFFF
        paint.textSize = w * 0.07f
        paint.textAlign = Paint.Align.CENTER
        c.drawText("<", w / 6f, h * 0.93f, paint)
        c.drawText(">", w * 5f / 6f, h * 0.93f, paint)
        c.drawText("^", w / 2f, h * 0.93f, paint)
        paint.textAlign = Paint.Align.LEFT

        // сундук
        drawChest(c, w, h)
        drawLevelsButton(c, w, h)
        if (showLevels) drawLevelsList(c, w, h)

        paint.textAlign = Paint.Align.LEFT

        if (dead) {
            val cost = continueCost()
            paint.color = 0xCC000000.toInt()
            c.drawRect(0f, 0f, w, h, paint)
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = w * 0.09f
            c.drawText("Монет: $collected", w / 2f, h * 0.42f, paint)
            paint.textSize = w * 0.065f
            c.drawText("Высота: $height м", w / 2f, h * 0.49f, paint)

            // кнопки
            val btnTop = h * 0.62f
            val btnBottom = h * 0.72f
            val half = w / 2f
            val pad = w * 0.04f

            val canBuy = collected >= cost
            paint.color = if (canBuy) 0xFF43A047.toInt() else 0xFF616161.toInt()
            c.drawRoundRect(RectF(pad, btnTop, half - pad / 2f, btnBottom), 14f, 14f, paint)
            paint.color = Color.WHITE
            paint.textSize = w * 0.042f
            c.drawText("Продолжить", (pad + half - pad / 2f) / 2f, btnTop + (btnBottom - btnTop) * 0.42f, paint)
            paint.textSize = w * 0.034f
            c.drawText(
                if (canBuy) "за $cost монет" else "нужно $cost",
                (pad + half - pad / 2f) / 2f, btnTop + (btnBottom - btnTop) * 0.78f, paint
            )

            paint.color = 0xFF5C6BC0.toInt()
            c.drawRoundRect(RectF(half + pad / 2f, btnTop, w - pad, btnBottom), 14f, 14f, paint)
            paint.color = Color.WHITE
            paint.textSize = w * 0.042f
            c.drawText("Заново", (half + pad / 2f + w - pad) / 2f, btnTop + (btnBottom - btnTop) * 0.58f, paint)
            paint.textAlign = Paint.Align.LEFT
        }
    }
}
