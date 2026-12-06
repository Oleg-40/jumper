package com.example.jumper

import android.app.Activity
import android.content.SharedPreferences
import android.os.Bundle
import android.view.WindowManager
import android.widget.FrameLayout

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var game: GameView
    private var bestCoins = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        prefs = getSharedPreferences("jumper", MODE_PRIVATE)
        bestCoins = prefs.getInt("bestCoins", 0)

        game = GameView(this)

        val root = FrameLayout(this)
        root.addView(
            game,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(root)

        game.onScore = { collected ->
            game.post { title = "Прыгун · " + collected + "  (рекорд: " + bestCoins + ")" }
        }

        // Экран смерти рисует сам GameView: монеты, высота,
        // кнопки «Продолжить» и «Заново». Системное окно не открываем —
        // иначе оно перекрывает экран и всё появляется мгновенно.
        game.onGameOver = { collected ->
            game.post {
                if (collected > bestCoins) {
                    bestCoins = collected
                    prefs.edit().putInt("bestCoins", bestCoins).apply()
                }
            }
        }

        title = "Прыгун · 0  (рекорд: " + bestCoins + ")"
    }
}
