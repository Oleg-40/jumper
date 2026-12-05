package com.example.jumper

import android.app.AlertDialog
import android.content.SharedPreferences
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var game: GameView
    private var bestCoins = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = getSharedPreferences("jumper", MODE_PRIVATE)
        bestCoins = prefs.getInt("bestCoins", 0)

        game = findViewById(R.id.game)

        game.onScore = { collected ->
            runOnUiThread { title = "Прыгун · $collected  (рекорд: $bestCoins)" }
        }

        game.onGameOver = { collected ->
            runOnUiThread {
                if (collected > bestCoins) {
                    bestCoins = collected
                    prefs.edit().putInt("bestCoins", bestCoins).apply()
                }
                AlertDialog.Builder(this)
                    .setTitle("Конец")
                    .setMessage("Монет собрано: $collected\nРекорд: $bestCoins\n\nЕщё раз?")
                    .setCancelable(false)
                    .setPositiveButton("Заново") { _, _ -> recreate() }
                    .setNegativeButton("Выход") { _, _ -> finish() }
                    .show()
            }
        }

        title = "Прыгун · 0  (рекорд: $bestCoins)"
    }
}
