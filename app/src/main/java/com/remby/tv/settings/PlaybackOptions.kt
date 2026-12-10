package com.remby.tv.settings

object SkipOutro {

    val steps: List<Int> = listOf(0, 10, 15, 30, 45, 60, 75, 90, 120, 150, 180)

    fun label(seconds: Int): String = if (seconds <= 0) "关" else "$seconds 秒"

    fun next(current: Int): Int {
        val index = steps.indexOf(current)
        return if (index < 0) steps.first() else steps[(index + 1) % steps.size]
    }
}
