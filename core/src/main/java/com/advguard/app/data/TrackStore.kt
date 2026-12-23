package com.advguard.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Resumo de um percurso guardado, para a lista. */
data class TrackSummary(
    val id: String,
    val name: String,
    val startTime: Long,
    val durationMs: Long,
    val distanceM: Double,
    val pointCount: Int,
)

/**
 * Guarda os percursos no telemóvel, um ficheiro CSV por percurso.
 * Cada ponto é acrescentado ao ficheiro assim que chega, por isso se a app
 * morrer a meio, o que já foi gravado não se perde.
 */
class TrackStore(context: Context) {
    private val dir = File(context.filesDir, "tracks").apply { mkdirs() }

    fun newTrackId(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun fileFor(id: String) = File(dir, "$id.csv")

    fun append(id: String, point: TrackPoint) {
        fileFor(id).appendText(point.toCsv() + "\n")
    }

    /**
     * Os pontos de um percurso, com a altitude ao nível do mar.
     *
     * No ficheiro das voltas gravadas fica sempre a altitude tal como o GPS a deu, e a correção é feita
     * aqui, ao ler. Assim serve também para as voltas antigas e nunca é aplicada duas vezes.
     * Os GPX importados mostram a altitude que trazem, sem mexer.
     */
    fun load(id: String): List<TrackPoint> {
        val points = loadRaw(id)
        return if (hasGpsAltitude(id)) points.map { it.atSeaLevel() } else points
    }

    /** Os pontos tal como estão no ficheiro (é assim que as voltas vão do relógio para o telemóvel). */
    fun loadRaw(id: String): List<TrackPoint> {
        val f = fileFor(id)
        if (!f.exists()) return emptyList()
        return f.readLines().mapNotNull { TrackPoint.fromCsv(it) }
    }

    fun delete(id: String) {
        fileFor(id).delete()
        nameFile(id).delete()
        changed()
    }

    /** O nome da volta fica num pequeno ficheiro ao lado dos pontos. */
    private fun nameFile(id: String) = File(dir, "$id.name")

    fun rename(id: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) nameFile(id).delete() else nameFile(id).writeText(clean)
        changed()
    }

    fun nameOf(id: String, fallbackTime: Long): String =
        nameFile(id).takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
            ?: displayName(fallbackTime)

    /** Guarda um percurso importado (de um GPX ou vindo do relógio/telemóvel) e devolve o id. */
    fun import(name: String, points: List<TrackPoint>, prefix: String = PREFIX_IMPORTED): String {
        var id = prefix + newTrackId()
        var n = 1
        while (fileFor(id).exists()) id = prefix + newTrackId() + "_" + n++
        fileFor(id).writeText(points.joinToString("") { it.toCsv() + "\n" })
        rename(id, name)
        return id
    }

    fun list(): List<TrackSummary> =
        dir.listFiles { f -> f.extension == "csv" }
            .orEmpty()
            .mapNotNull { f ->
                val id = f.nameWithoutExtension
                val pts = loadRaw(id)
                if (pts.isEmpty()) return@mapNotNull null
                TrackSummary(
                    id = id,
                    name = nameOf(id, pts.first().time),
                    startTime = pts.first().time,
                    durationMs = pts.last().time - pts.first().time,
                    distanceM = pts.totalDistance(),
                    pointCount = pts.size,
                )
            }
            .sortedByDescending { it.startTime }

    companion object {
        /** Percursos que não foram gravados pela app: GPX importados ou enviados do telemóvel para o relógio. */
        const val PREFIX_IMPORTED = "imp_"

        /** Se o ficheiro deste percurso tem a altitude do GPS (elipsoide) e precisa de correção ao ler. */
        fun hasGpsAltitude(id: String) = !id.startsWith(PREFIX_IMPORTED)

        private val _changes = MutableStateFlow(0)

        /** Muda sempre que um percurso é importado, apagado ou renomeado (para os ecrãs se atualizarem). */
        val changes: StateFlow<Int> = _changes.asStateFlow()

        fun changed() { _changes.value++ }

        fun displayName(time: Long): String =
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.forLanguageTag("pt-PT")).format(Date(time))
    }
}
