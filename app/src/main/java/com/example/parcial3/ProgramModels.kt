package com.example.parcial3

data class ControlPoint(
    val minuteMark: Float,
    val frequencyHz: Float,
    val ledAmplitudePct: Float,
    val patternId: Int
)

enum class NeuroProgram(
    val code: String,
    val title: String,
    val durationMinutes: Int,
    val points: List<ControlPoint>
) {
    A0(
        code = "A0",
        title = "A0 - Acondicionamiento de Relajación (15 min)",
        durationMinutes = 15,
        points = listOf(
            ControlPoint(0f, 18f, 50f, 1),
            ControlPoint(3f, 11.4f, 100f, 1),
            ControlPoint(5f, 7f, 80f, 1),
            ControlPoint(12f, 7f, 50f, 1),
            ControlPoint(14f, 29f, 100f, 1),
            ControlPoint(15f, 40f, 0f, 1)
        )
    ),
    A3(
        code = "A3",
        title = "A3 - Onda Beta Alta Energía (30 min)",
        durationMinutes = 30,
        points = listOf(
            ControlPoint(0f, 18f, 100f, 2),
            ControlPoint(3f, 24f, 100f, 2),
            ControlPoint(6f, 18f, 100f, 1),
            ControlPoint(9f, 30f, 100f, 5),
            ControlPoint(12f, 20f, 100f, 1),
            ControlPoint(15f, 36f, 100f, 4),
            ControlPoint(18f, 18f, 100f, 1),
            ControlPoint(21f, 34f, 100f, 7),
            ControlPoint(24f, 18f, 100f, 1),
            ControlPoint(27f, 36f, 100f, 6),
            ControlPoint(29f, 20f, 100f, 1),
            ControlPoint(30f, 36f, 100f, 2)
        )
    );

    fun evaluateAt(elapsedMinutes: Float): ControlPoint {
        val clamped = elapsedMinutes.coerceIn(0f, durationMinutes.toFloat())
        for (i in 0 until points.size - 1) {
            val p1 = points[i]
            val p2 = points[i + 1]
            if (clamped >= p1.minuteMark && clamped <= p2.minuteMark) {
                val span = (p2.minuteMark - p1.minuteMark).coerceAtLeast(0.0001f)
                val fraction = (clamped - p1.minuteMark) / span
                val freq = p1.frequencyHz + (p2.frequencyHz - p1.frequencyHz) * fraction
                val amp = p1.ledAmplitudePct + (p2.ledAmplitudePct - p1.ledAmplitudePct) * fraction
                return ControlPoint(clamped, freq, amp, p1.patternId)
            }
        }
        return points.last()
    }
}