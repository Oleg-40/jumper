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

    // камера и платформы
    private var camY = 0f
    private var topScore = 0f
    private var platforms = mutableListOf<Plat>()
    private var collected = 0

    private var running = false
    private var dead = false
    private var lastTick = 0L
    private var timeMs = 0L

    private class Plat(val x: Float, var y: Float, val width: Float, var coin: Boolean)

    private val ticker = object : Runnable {
        override fun run() {
            if (running) step()
            ui.postDelayed(this, 16L)
        }
    }

    init {
        isFocusable = true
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
        dead = false
        collected = 0
        camY = 0f
        topScore = 0f
        timeMs = 0L
        lastTick = System.nanoTime()

        heroW = w * 0.10f
        heroH = heroW
        heroX = w * 0.5f - heroW / 2f
        heroY = h * 0.72f
        heroVy = 0f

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
        platforms.add(Plat(px, y, pw, coin))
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

        // столкновение сверху с платформами
        if (heroVy > 0f) {
            for (p in platforms) {
                val feet = heroY + heroH
                val withinX = heroX + heroW > p.x + 4f && heroX < p.x + p.width - 4f
                if (withinX && feet >= p.y && feet <= p.y + 26f) {
                    heroY = p.y - heroH
                    heroVy = -jumpPower
                    if (p.coin) {
                        p.coin = false
                        collected++
                        onScore?.invoke(collected)
                    }
                }
            }
        }

        // камера — когда герой выше середины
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
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            if (dead) {
                reset()
            } else {
                if (heroVy > 0f) heroVy = -jumpPower * 0.72f
            }
        }
        return true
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
            paint.color = 0xFF4FC3F7.toInt()
            c.drawRoundRect(RectF(p.x, p.y, p.x + p.width, p.y + 18f), 9f, 9f, paint)
            paint.color = 0x33000000
            c.drawRoundRect(RectF(p.x, p.y + 13f, p.x + p.width, p.y + 18f), 6f, 6f, paint)
            if (p.coin) {
                val cx = p.x + p.width / 2f
                val cy = p.y - 18f
                paint.color = 0xFFFFD277.toInt()
                c.drawCircle(cx, cy, 9f, paint)
                paint.color = 0xFFFFF3C4.toInt()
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

        // счёт
        paint.color = Color.WHITE
        paint.textSize = w * 0.065f
        paint.textAlign = Paint.Align.LEFT
        c.drawText("Монеты: $collected", 28f, w * 0.10f, paint)

        val height = (topScore / 10f).toInt()
        paint.textAlign = Paint.Align.RIGHT
        paint.textSize = w * 0.05f
        c.drawText("Высота: $height м", w - 28f, w * 0.10f, paint)
        paint.textAlign = Paint.Align.LEFT

        if (dead) {
            paint.color = 0xCC000000.toInt()
            c.drawRect(0f, 0f, w, h, paint)
            paint.color = Color.WHITE
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = w * 0.10f
                        c.drawText("Монет: $collected", w / 2f, h * 0.50f, paint)
            c.drawText("Высота: $height м", w / 2f, h * 0.56f, paint)
            c.drawText("Монет: $collected", w / 2f, h * 0.50f, 
            paint)c.drawText("Высота: $height м", w / 2f, h * 0.56f, paint)
            paint.color = 0xFFFFD277.toInt()
            c.drawText("Нажмите, чтобы начать заново", w / 2f, h * 0.66f, paint)
            paint.textAlign = Paint.Align.LEFT
        }
    }
}
