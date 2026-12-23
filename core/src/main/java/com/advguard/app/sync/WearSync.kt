package com.advguard.app.sync

import android.content.Context
import android.net.Uri
import com.advguard.app.data.TrackPoint
import com.google.android.gms.wearable.Asset
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Um percurso que chegou do outro aparelho. */
data class ReceivedTrack(val name: String, val points: List<TrackPoint>, val imported: Boolean)

/**
 * Envia percursos entre o telemóvel e o relógio pela ligação Bluetooth que já existe
 * entre os dois (a "Data Layer" do Wear OS). Funciona porque as duas apps têm o mesmo
 * nome de pacote (com.advguard.app) e estão assinadas com a mesma chave.
 *
 * Os pontos vão como texto CSV comprimido, que é o mesmo formato em que ficam guardados.
 */
object WearSync {
    /** Telemóvel -> relógio: um percurso para seguir. */
    const val PATH_ROUTE = "/advguard/route"

    /** Relógio -> telemóvel: uma volta gravada no relógio. */
    const val PATH_TRACK = "/advguard/track"

    private const val KEY_NAME = "name"
    private const val KEY_POINTS = "points"
    private const val KEY_IMPORTED = "imported"

    /**
     * As voltas do relógio (PATH_TRACK) vão com a altitude do GPS, tal como estão no ficheiro; o telemóvel
     * corrige-a ao ler. Se for um percurso importado, [imported] avisa que a altitude não é para corrigir.
     *
     * Envia e devolve quantos aparelhos estão ligados (0 = nenhum, fica à espera e segue quando ligar).
     */
    suspend fun send(context: Context, path: String, name: String, points: List<TrackPoint>, imported: Boolean = false): Int {
        val nodes = runCatching { Wearable.getNodeClient(context).connectedNodes.await() }.getOrDefault(emptyList())
        val csv = points.joinToString("") { it.toCsv() + "\n" }.toByteArray()
        val now = System.currentTimeMillis()
        val request = PutDataMapRequest.create("$path/$now").apply {
            dataMap.putString(KEY_NAME, name)
            dataMap.putAsset(KEY_POINTS, Asset.createFromBytes(gzip(csv)))
            dataMap.putBoolean(KEY_IMPORTED, imported)
            dataMap.putLong("sent", now)
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request).await()
        return nodes.size
    }

    /** O id deste aparelho, para ignorar o que foi ele próprio a enviar. */
    suspend fun localNodeId(context: Context): String =
        Wearable.getNodeClient(context).localNode.await().id

    /** Lê um percurso recebido. */
    suspend fun read(context: Context, item: DataItem): ReceivedTrack? {
        val map = DataMapItem.fromDataItem(item).dataMap
        val asset = map.getAsset(KEY_POINTS) ?: return null
        val response = Wearable.getDataClient(context).getFdForAsset(asset).await()
        val bytes = response.inputStream.use { gunzip(it.readBytes()) }
        val points = String(bytes).lineSequence().mapNotNull { TrackPoint.fromCsv(it) }.toList()
        return ReceivedTrack(map.getString(KEY_NAME) ?: "Percurso", points, map.getBoolean(KEY_IMPORTED, false))
    }

    /** Depois de guardado, apaga o envio para não ficar a ocupar espaço nos dois aparelhos. */
    suspend fun delete(context: Context, uri: Uri) {
        runCatching { Wearable.getDataClient(context).deleteDataItems(uri).await() }
    }

    private fun gzip(data: ByteArray): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(data) } }.toByteArray()

    private fun gunzip(data: ByteArray): ByteArray = GZIPInputStream(data.inputStream()).use { it.readBytes() }
}
