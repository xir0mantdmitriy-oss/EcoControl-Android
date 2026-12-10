package ua.ecoflowapp.ui

import kotlin.math.abs
import kotlin.math.roundToInt

internal fun watts(value: Float?): String = if (value == null) "—" else "${abs(value).roundToInt()} Вт"

internal fun duration(minutes: Int?): String? {
    if (minutes == null || minutes <= 0 || minutes >= 5999) return null
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m хв"
        m == 0 -> "$h год"
        else -> "$h год $m хв"
    }
}

internal fun sum(vararg values: Float?): Float? =
    if (values.all { it == null }) null else values.sumOf { (it ?: 0f).toDouble() }.toFloat()

internal fun dcInputTitle(type: Int?): String = when (type) {
    1 -> "Автомобіль"
    2 -> "Сонячні панелі"
    else -> "DC-вхід"
}
