package com.example.jumper

import android.app.Activity
import android.app.AlertDialog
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

        game.onGameOver = { collected ->
            game.post {
                if (collected > bestCoins) {
                    bestCoins = collected
                    prefs.edit().putInt("bestCoins", bestCoins).apply()
                }
                AlertDialog.Builder(this)
                    .setTitle("Конец")
                    .setMessage("Монет собрано: " + collected + "\nРекорд: " + bestCoins + "\n\nЕщё раз?")
                    .setCancelable(false)
                    .setPositiveButton("Заново") { _, _ -> game.restart() }
                    .setNegativeButton("Выход") { _, _ -> finish() }
                    .show()
            }
        }

        title = "Прыгун · 0  (рекорд: " + bestCoins + ")"
    }
}
